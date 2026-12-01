package com.prateekmahendrakar.metadatawiper.metadata.audiotag

import com.prateekmahendrakar.metadatawiper.metadata.MetadataCategory
import com.prateekmahendrakar.metadatawiper.metadata.MetadataItem
import com.prateekmahendrakar.metadatawiper.metadata.MetadataLabel
import com.prateekmahendrakar.metadatawiper.metadata.MetadataWarning
import com.prateekmahendrakar.metadatawiper.metadata.MetadataWarningKind
import com.prateekmahendrakar.metadatawiper.metadata.StripOptions
import com.prateekmahendrakar.metadatawiper.metadata.cover.CoverArt
import com.prateekmahendrakar.metadatawiper.metadata.io.BinaryReader
import com.prateekmahendrakar.metadatawiper.metadata.io.FileSpan
import com.prateekmahendrakar.metadatawiper.metadata.io.Splice
import java.nio.channels.SeekableByteChannel

/*
 * Plans the tags in front of and behind an audio stream. Every tag is cut, except that with
 * StripOptions.keepMediaInfo the first leading ID3v2 tag is rewritten with only its song info
 * (cover art cleaned), and an ID3v1 tag keeps its title, artist, album, track and genre with
 * the year and comment zeroed. Items are the same whatever the options, so inspecting a file
 * and stripping it report the same findings. A container that keeps song info somewhere else
 * (FLAC's Vorbis comment) passes keepsTags = false, and then every tag is cut.
 */
class AudioTagPlanner(private val channel: SeekableByteChannel) {

    // region State

    private val id3Reader = Id3v2Reader(channel)
    private val reader = BinaryReader(channel)

    private val id3v1KeptFields = setOf("TIT2", "TPE1", "TALB", "TRCK", "TCON")

    private companion object {
        const val APIC = "APIC"
        const val MAX_COVER_FRAME_SIZE = CoverArt.MAX_SIZE + Id3v2Reader.PREVIEW_LENGTH
        const val ID3V1_SIZE = 128
        const val ID3V1_YEAR_START = 93
        const val ID3V1_COMMENT_START = 97
        const val ID3V1_TRACK_MARKER = 125
        const val ID3V1_TRACK = 126
        const val ID3V1_GENRE = 127
        const val NO_GENRE = 255
    }

    // endregion State

    // region Methods

    fun plan(leading: List<FileSpan>,
             trailing: List<TrailingTag>,
             options: StripOptions,
             keepsTags: Boolean = true): AudioTagPlan {
        val items = mutableListOf<MetadataItem>()
        val warnings = linkedSetOf<MetadataWarning>()
        val splices = mutableListOf<Splice>()

        for ((index, span) in leading.withIndex()) {
            val tag = id3Reader.read(span.start)
            val keepsFrames = keepsTags && index == 0 && tag.isDamaged == false
            val covers = if (keepsFrames) coverContents(span.start, tag.majorVersion) else emptyMap()
            items += id3Items(tag, span) { frameIndex, frame -> keepsFrames && isKept(frameIndex, frame, covers) }
            covers.values.forEach { items += it }
            if (tag.isDamaged) {
                warnings += MetadataWarning(MetadataWarningKind.DamagedTag)
            }

            // A cleaned file may never be larger than the original, so a tag that would grow is cut instead.
            val rewritten = if (keepsFrames && options.keepMediaInfo) rewrite(span.start, tag.majorVersion, covers, options) else null
            splices += Splice(span, rewritten?.takeIf { it.size <= span.length } ?: ByteArray(0))
        }

        for (tag in trailing) {
            items += trailingItems(tag, keepsTags)
            if (tag.isDamaged) {
                warnings += MetadataWarning(MetadataWarningKind.DamagedTag)
            }
            val rewritten = if (keepsTags && tag.kind == TrailingTagKind.Id3v1 && options.keepMediaInfo) rewriteId3v1(tag.span) else null
            splices += Splice(tag.span, rewritten ?: ByteArray(0))
        }
        return AudioTagPlan(items, warnings.toList(), splices.sortedBy { it.span.start })
    }

    // A damaged tag is listed as a whole as well, since the frames read before the damage may not be all it holds.
    private fun id3Items(tag: Id3Tag,
                         span: FileSpan,
                         isKept: (Int, Id3Frame) -> Boolean): List<MetadataItem> {
        val items = tag.frames.mapIndexed { index, frame -> Id3FrameLabels.item(frame, isKept(index, frame)) }
        if (tag.isDamaged) {
            return items + MetadataItem(MetadataCategory.Other, MetadataLabel.TAGS, "ID3v2", span.length)
        }
        return items
    }

    private fun trailingItems(tag: TrailingTag,
                              keepsTags: Boolean): List<MetadataItem> {
        val id3Tag = tag.id3Tag
        if (id3Tag != null) {
            return id3Items(id3Tag, tag.span) { _, _ -> false }
        }
        val isId3v1 = keepsTags && tag.kind == TrailingTagKind.Id3v1
        val items = tag.fields.map { Id3FrameLabels.item(it, 0, isKept = isId3v1 && it.key in id3v1KeptFields) }
        if (tag.isDamaged) {
            return items + MetadataItem(MetadataCategory.Other, MetadataLabel.TAGS, tag.kind.name, tag.span.length)
        }
        return items
    }

    private fun isKept(index: Int,
                       frame: Id3Frame,
                       covers: Map<Int, List<MetadataItem>>): Boolean {
        if (frame.isPlain == false || frame.id !in Id3FrameLabels.mediaInfoFrames) {
            return false
        }
        return if (frame.id == APIC) index in covers else frame.size <= Id3FrameLabels.MAX_KEPT_TEXT_FRAME_SIZE
    }

    // The metadata inside each cover picture that can be kept, by frame index.
    private fun coverContents(start: Long,
                              majorVersion: Int): Map<Int, List<MetadataItem>> {
        val covers = mutableMapOf<Int, List<MetadataItem>>()
        id3Reader.rewrite(start) { index, frame, payload ->
            if (frame.id == APIC && frame.size <= MAX_COVER_FRAME_SIZE) {
                val bytes = payload()
                val imageStart = Id3FrameDecoder.pictureDataOffset(bytes, majorVersion)
                if (imageStart != null) {
                    CoverArt.inspect(bytes.copyOfRange(imageStart, bytes.size))?.let { covers[index] = it }
                }
            }
            null
        }
        return covers
    }

    private fun rewrite(start: Long,
                        majorVersion: Int,
                        covers: Map<Int, List<MetadataItem>>,
                        options: StripOptions): ByteArray? {
        return id3Reader.rewrite(start) { index, frame, payload ->
            when {
                isKept(index, frame, covers) == false -> null
                frame.id != APIC -> payload()
                else -> {
                    val bytes = payload()
                    val imageStart = Id3FrameDecoder.pictureDataOffset(bytes, majorVersion)
                    val cleaned = imageStart?.let { CoverArt.clean(bytes.copyOfRange(it, bytes.size), options) }
                    if (imageStart == null || cleaned == null) null else bytes.copyOf(imageStart) + cleaned
                }
            }
        }
    }

    // The same 128 bytes with the year and comment zeroed, or null when no kept field has a value.
    private fun rewriteId3v1(span: FileSpan): ByteArray? {
        reader.seek(span.start)
        val bytes = reader.readBytes(ID3V1_SIZE)
        val hasTrack = bytes[ID3V1_TRACK_MARKER] == 0.toByte() && bytes[ID3V1_TRACK] != 0.toByte()
        bytes.fill(0, ID3V1_YEAR_START, ID3V1_COMMENT_START)
        bytes.fill(0, ID3V1_COMMENT_START, if (hasTrack) ID3V1_TRACK_MARKER else ID3V1_GENRE)

        val hasText = (3 until ID3V1_YEAR_START).any { bytes[it] != 0.toByte() && bytes[it] != ' '.code.toByte() }
        val hasGenre = bytes[ID3V1_GENRE].toInt() and 0xFF != NO_GENRE
        return if (hasText || hasTrack || hasGenre) bytes else null
    }

    // endregion Methods
}
