package com.prateekmahendrakar.metadatawiper.metadata.flac

import com.prateekmahendrakar.metadatawiper.metadata.MetadataCategory
import com.prateekmahendrakar.metadatawiper.metadata.MetadataItem
import com.prateekmahendrakar.metadatawiper.metadata.MetadataLabel
import com.prateekmahendrakar.metadatawiper.metadata.MetadataWarning
import com.prateekmahendrakar.metadatawiper.metadata.MetadataWarningKind
import com.prateekmahendrakar.metadatawiper.metadata.StripOptions
import com.prateekmahendrakar.metadatawiper.metadata.audiotag.AudioTagPlanner
import com.prateekmahendrakar.metadatawiper.metadata.audiotag.Id3v2Reader
import com.prateekmahendrakar.metadatawiper.metadata.audiotag.TrailingTagReader
import com.prateekmahendrakar.metadatawiper.metadata.audiotag.VorbisCommentPlanner
import com.prateekmahendrakar.metadatawiper.metadata.cover.FlacPicture
import com.prateekmahendrakar.metadatawiper.metadata.io.BinaryReader
import com.prateekmahendrakar.metadatawiper.metadata.io.BlankedRange
import com.prateekmahendrakar.metadatawiper.metadata.io.FileSpan
import com.prateekmahendrakar.metadatawiper.metadata.io.Splice
import java.nio.channels.SeekableByteChannel

/*
 * Works out what a FLAC file holds and what a strip cuts. FLAC holds no absolute offsets (seek
 * points count from the first frame), so metadata blocks are cut and the frames are copied byte
 * for byte. STREAMINFO, SEEKTABLE and CUESHEET are kept. ID3 tags in front of `fLaC` and tags
 * after the audio are cut whatever the options say, because FLAC keeps its song info in the
 * Vorbis comment: with StripOptions.keepMediaInfo the first comment keeps its song fields and
 * PICTURE blocks keep their cleaned image. The last block kept gets the last-block flag.
 */
class FlacStripPlanner(private val input: SeekableByteChannel,
                       private val options: StripOptions) {

    // region State

    private val reader = BinaryReader(input)

    private val items = mutableListOf<MetadataItem>()
    private val warnings = linkedSetOf<MetadataWarning>()

    private val keptTypes = setOf(FlacBlockReader.STREAMINFO, FlacBlockReader.SEEKTABLE, FlacBlockReader.CUESHEET)

    // `flac --keep-foreign-metadata` stores the original WAV or AIFF chunks, `bext` included, in these.
    private val foreignMetadataIds = setOf("riff", "aiff")

    private companion object {
        const val APPLICATION_ID_SIZE = 4
    }

    // endregion State

    // region Methods

    fun plan(): FlacStripPlan {
        val leading = Id3v2Reader(input).leadingTagSpans()
        val blocks = FlacBlockReader(reader).read(leading.lastOrNull()?.end ?: 0L)
        val trailing = TrailingTagReader(input).read(blocks.last().span.end)
        val tags = AudioTagPlanner(input).plan(leading, trailing, options, keepsTags = false)
        items += tags.items
        warnings += tags.warnings

        var hasComment = false
        val outcomes = blocks.map { block ->
            when (block.type) {
                in keptTypes -> FlacBlockOutcome(block, keep = true)
                FlacBlockReader.VORBIS_COMMENT -> planComment(block, keepsTags = hasComment == false).also { hasComment = true }
                FlacBlockReader.PICTURE -> planPicture(block)
                FlacBlockReader.APPLICATION -> planApplication(block)
                FlacBlockReader.PADDING -> planPadding(block)
                else -> cut(block, MetadataItem(MetadataCategory.Other, MetadataLabel.UNKNOWN_CHUNK, block.type.toString(), block.dataLength))
            }
        }
        val audioSplices = planAudioEnd(FileSpan(blocks.last().span.end, trailing.minOfOrNull { it.span.start } ?: reader.size))
        val splices = tags.splices + blockSplices(outcomes) + audioSplices
        return FlacStripPlan(items, warnings.toList(), splices.sortedBy { it.span.start })
    }

    private fun planAudioEnd(audio: FileSpan): List<Splice> {
        val end = FlacAudioEnd(reader).apply { find(audio) }
        val extra = end.extra ?: return emptyList()
        if (end.isCertain == false) {
            warnings += MetadataWarning(MetadataWarningKind.UnreferencedDataKept, listOf(extra.length.toString()))
            return emptyList()
        }
        items += MetadataItem(MetadataCategory.EmbeddedMedia, MetadataLabel.AFTER_AUDIO, byteSize = extra.length)
        return listOf(Splice(extra))
    }

    // Kept and rewritten blocks keep their order. Only the last of them may carry the last-block flag.
    private fun blockSplices(outcomes: List<FlacBlockOutcome>): List<Splice> {
        val lastWritten = outcomes.indexOfLast { it.keep || it.replacement != null }
        return outcomes.mapIndexedNotNull { index, outcome ->
            val block = outcome.block
            val isLast = index == lastWritten
            val replacement = outcome.replacement
            when {
                replacement != null -> Splice(block.span, FlacBlockReader.header(block.type, replacement.size.toLong(), isLast) + replacement)
                outcome.keep == false -> Splice(block.span)
                block.isLast == isLast -> null
                else -> Splice(FileSpan(block.span.start, block.span.start + FlacBlockReader.BLOCK_HEADER_SIZE),
                               FlacBlockReader.header(block.type, block.dataLength, isLast))
            }
        }
    }

    private fun planComment(block: FlacBlock,
                            keepsTags: Boolean): FlacBlockOutcome {
        val plan = VorbisCommentPlanner.plan(data(block), options, keepsTags)
        items += plan.items
        warnings += plan.warnings
        return rewritten(block, plan.rewritten)
    }

    // The picture's own metadata is listed only when it can be kept, as it's cleaned then; otherwise the whole picture goes.
    private fun planPicture(block: FlacBlock): FlacBlockOutcome {
        val picture = FlacPicture.parse(data(block))
        val coverItems = picture?.coverItems()
        val category = if (coverItems == null) MetadataCategory.Thumbnail else MetadataCategory.MediaInfo
        items += MetadataItem(category, MetadataLabel.COVER_ART, picture?.description.orEmpty(), block.dataLength)
        coverItems?.let { items += it }

        val cleaned = if (coverItems != null && options.keepMediaInfo) picture.cleaned(options) else null
        return rewritten(block, cleaned)
    }

    private fun planApplication(block: FlacBlock): FlacBlockOutcome {
        val id = if (block.dataLength >= APPLICATION_ID_SIZE) String(dataPrefix(block, APPLICATION_ID_SIZE), Charsets.ISO_8859_1) else ""
        val item = if (id in foreignMetadataIds) {
            MetadataItem(MetadataCategory.EmbeddedMedia, MetadataLabel.EMBEDDED_DATA, id, block.dataLength)
        } else {
            MetadataItem(MetadataCategory.Other, MetadataLabel.APPLICATION_EXTENSION, id.trim(), block.dataLength)
        }
        return cut(block, item)
    }

    // Taggers reuse padding without always zeroing it, so it's cut either way, but only reported when something is left in it.
    private fun planPadding(block: FlacBlock): FlacBlockOutcome {
        if (BlankedRange(FileSpan(block.dataStart, block.span.end)).isAlreadyBlank(reader)) {
            return FlacBlockOutcome(block, keep = false)
        }
        return cut(block, MetadataItem(MetadataCategory.Other, MetadataLabel.LEFTOVER_DATA, byteSize = block.dataLength))
    }

    private fun cut(block: FlacBlock,
                    item: MetadataItem): FlacBlockOutcome {
        items += item
        return FlacBlockOutcome(block, keep = false)
    }

    // A cleaned file may never be larger than the original, so a block that would grow is cut instead.
    private fun rewritten(block: FlacBlock,
                          data: ByteArray?): FlacBlockOutcome {
        val fits = data != null && data.size <= block.dataLength
        return FlacBlockOutcome(block, keep = false, replacement = if (fits) data else null)
    }

    private fun data(block: FlacBlock): ByteArray = dataPrefix(block, block.dataLength.toInt())

    private fun dataPrefix(block: FlacBlock,
                           length: Int): ByteArray {
        reader.seek(block.dataStart)
        return reader.readBytes(length)
    }

    // endregion Methods
}
