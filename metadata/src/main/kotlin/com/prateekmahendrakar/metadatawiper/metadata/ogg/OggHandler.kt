package com.prateekmahendrakar.metadatawiper.metadata.ogg

import com.prateekmahendrakar.metadatawiper.metadata.FileFormat
import com.prateekmahendrakar.metadatawiper.metadata.FormatHandler
import com.prateekmahendrakar.metadatawiper.metadata.InspectionResult
import com.prateekmahendrakar.metadatawiper.metadata.StripOptions
import com.prateekmahendrakar.metadatawiper.metadata.StripReport
import com.prateekmahendrakar.metadatawiper.metadata.io.BinaryReader
import java.io.OutputStream
import java.nio.channels.SeekableByteChannel

/*
 * Strips Ogg Vorbis and Opus, including chained files. See OggStripPlanner for what changes.
 * Other Ogg codecs (FLAC, Speex, Theora) and multiplexed files are refused as not yet
 * supported. The two formats differ only in their name: a chained file may hold both.
 */
class OggHandler(override val format: FileFormat) : FormatHandler {

    init {
        require(format == FileFormat.Ogg || format == FileFormat.Opus) { "OggHandler doesn't handle $format" }
    }

    // region Methods

    // The items don't depend on the options, only the rewritten comments do, so an inspection skips keeping anything.
    override fun inspect(input: SeekableByteChannel): InspectionResult {
        val plan = OggStripPlanner(input, StripOptions(keepMediaInfo = false)).plan()
        return InspectionResult(format, plan.items, plan.warnings)
    }

    // The whole file is planned, every CRC checked, before the first byte is written, so a rejected file produces no output.
    override fun strip(input: SeekableByteChannel,
                       output: OutputStream,
                       options: StripOptions): StripReport {
        val plan = OggStripPlanner(input, options).plan()
        OggStreamWriter.write(BinaryReader(input), output, plan)
        return StripReport.of(plan.items, plan.warnings, options, orientationWritten = false)
    }

    // endregion Methods
}
