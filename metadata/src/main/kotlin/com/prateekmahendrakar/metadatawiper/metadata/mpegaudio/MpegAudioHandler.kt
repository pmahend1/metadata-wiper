package com.prateekmahendrakar.metadatawiper.metadata.mpegaudio

import com.prateekmahendrakar.metadatawiper.metadata.FileFormat
import com.prateekmahendrakar.metadatawiper.metadata.FormatHandler
import com.prateekmahendrakar.metadatawiper.metadata.InspectionResult
import com.prateekmahendrakar.metadatawiper.metadata.MetadataCategory
import com.prateekmahendrakar.metadatawiper.metadata.MetadataItem
import com.prateekmahendrakar.metadatawiper.metadata.MetadataLabel
import com.prateekmahendrakar.metadatawiper.metadata.MetadataWarning
import com.prateekmahendrakar.metadatawiper.metadata.MetadataWarningKind
import com.prateekmahendrakar.metadatawiper.metadata.StripOptions
import com.prateekmahendrakar.metadatawiper.metadata.StripReport
import com.prateekmahendrakar.metadatawiper.metadata.audiotag.AudioTagPlanner
import com.prateekmahendrakar.metadatawiper.metadata.audiotag.Id3v2Reader
import com.prateekmahendrakar.metadatawiper.metadata.audiotag.TrailingTagReader
import com.prateekmahendrakar.metadatawiper.metadata.io.BinaryReader
import com.prateekmahendrakar.metadatawiper.metadata.io.Splice
import com.prateekmahendrakar.metadatawiper.metadata.io.SplicedCopy
import java.io.OutputStream
import java.nio.channels.SeekableByteChannel

/*
 * Strips MP3 (and MP2) and raw ADTS AAC. Neither container holds an offset, so tags are cut
 * rather than blanked and the audio frames are copied byte for byte, the Xing/LAME frame with
 * its seek table and gapless info included. Bytes between frames that aren't a tag are kept,
 * because they may be audio a damaged header hides; bytes after the last frame are cut.
 */
class MpegAudioHandler(override val format: FileFormat) : FormatHandler {

    init {
        require(format == FileFormat.Mp3 || format == FileFormat.Aac) { "MpegAudioHandler doesn't handle $format" }
    }

    // region Methods

    // The items don't depend on the options, only the rewritten tags do, so an inspection skips rewriting.
    override fun inspect(input: SeekableByteChannel): InspectionResult {
        val plan = plan(input, StripOptions(keepMediaInfo = false))
        return InspectionResult(format, plan.items, plan.warnings)
    }

    // The whole file is planned before the first byte is written, so a rejected file produces no output.
    override fun strip(input: SeekableByteChannel,
                       output: OutputStream,
                       options: StripOptions): StripReport {
        val plan = plan(input, options)
        SplicedCopy.write(BinaryReader(input), output, plan.splices)
        return StripReport.of(plan.items, plan.warnings, options, orientationWritten = false)
    }

    private fun plan(input: SeekableByteChannel,
                     options: StripOptions): Plan {
        val leading = Id3v2Reader(input).leadingTagSpans()
        val audioStart = leading.lastOrNull()?.end ?: 0L
        val trailing = TrailingTagReader(input).read(audioStart)
        val audioEnd = trailing.minOfOrNull { it.span.start } ?: input.size()
        val frames = AudioFrameWalker(input, format).walk(audioStart, audioEnd)
        val tags = AudioTagPlanner(input).plan(leading, trailing, options)

        val items = tags.items.toMutableList()
        val warnings = tags.warnings.toMutableList()
        val splices = tags.splices.toMutableList()
        for (span in frames.tags) {
            items += MetadataItem(MetadataCategory.Other, MetadataLabel.TAGS, byteSize = span.length)
            splices += Splice(span)
        }
        frames.trailing?.let {
            items += MetadataItem(MetadataCategory.EmbeddedMedia, MetadataLabel.AFTER_AUDIO, byteSize = it.length)
            splices += Splice(it)
        }
        if (frames.gaps.isNotEmpty()) {
            warnings += MetadataWarning(MetadataWarningKind.UnreferencedDataKept, listOf(frames.gaps.sumOf { it.length }.toString()))
        }
        return Plan(items, warnings.distinct(), splices.sortedBy { it.span.start })
    }

    // endregion Methods

    private class Plan(val items: List<MetadataItem>,
                       val warnings: List<MetadataWarning>,
                       val splices: List<Splice>)
}
