package com.prateekmahendrakar.metadatawiper.metadata.wav

import com.prateekmahendrakar.metadatawiper.metadata.FileFormat
import com.prateekmahendrakar.metadatawiper.metadata.FormatHandler
import com.prateekmahendrakar.metadatawiper.metadata.InspectionResult
import com.prateekmahendrakar.metadatawiper.metadata.StripOptions
import com.prateekmahendrakar.metadatawiper.metadata.StripReport
import com.prateekmahendrakar.metadatawiper.metadata.io.BinaryReader
import com.prateekmahendrakar.metadatawiper.metadata.io.SplicedCopy
import java.io.OutputStream
import java.nio.channels.SeekableByteChannel

// Strips WAV, RF64 and BW64. See WavStripPlanner for what is cut and kept.
class WavHandler : FormatHandler {

    // region State

    override val format = FileFormat.Wav

    // endregion State

    // region Methods

    // The items don't depend on the options, only the rewritten chunks do, so an inspection skips rewriting.
    override fun inspect(input: SeekableByteChannel): InspectionResult {
        val plan = WavStripPlanner(input, StripOptions(keepMediaInfo = false)).plan()
        return InspectionResult(format, plan.items, plan.warnings)
    }

    // The whole file is planned before the first byte is written, so a rejected file produces no output.
    override fun strip(input: SeekableByteChannel,
                       output: OutputStream,
                       options: StripOptions): StripReport {
        val plan = WavStripPlanner(input, options).plan()
        SplicedCopy.write(BinaryReader(input), output, plan.splices)
        return StripReport.of(plan.items, plan.warnings, options, orientationWritten = false)
    }

    // endregion Methods
}
