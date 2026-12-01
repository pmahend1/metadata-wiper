package com.prateekmahendrakar.metadatawiper.metadata.flac

import com.prateekmahendrakar.metadatawiper.metadata.FileFormat
import com.prateekmahendrakar.metadatawiper.metadata.FormatHandler
import com.prateekmahendrakar.metadatawiper.metadata.InspectionResult
import com.prateekmahendrakar.metadatawiper.metadata.StripOptions
import com.prateekmahendrakar.metadatawiper.metadata.StripReport
import com.prateekmahendrakar.metadatawiper.metadata.io.BinaryReader
import com.prateekmahendrakar.metadatawiper.metadata.io.SplicedCopy
import java.io.OutputStream
import java.nio.channels.SeekableByteChannel

/*
 * Strips FLAC. See FlacStripPlanner for what is cut and kept. Data appended after the last
 * frame other than a known tag isn't found: frames don't state their length, so the end of
 * the audio can't be told apart from what follows it without decoding.
 */
class FlacHandler : FormatHandler {

    // region State

    override val format = FileFormat.Flac

    // endregion State

    // region Methods

    // The items don't depend on the options, only the rewritten blocks do, so an inspection skips rewriting.
    override fun inspect(input: SeekableByteChannel): InspectionResult {
        val plan = FlacStripPlanner(input, StripOptions(keepMediaInfo = false)).plan()
        return InspectionResult(format, plan.items, plan.warnings)
    }

    // The whole file is planned before the first byte is written, so a rejected file produces no output.
    override fun strip(input: SeekableByteChannel,
                       output: OutputStream,
                       options: StripOptions): StripReport {
        val plan = FlacStripPlanner(input, options).plan()
        SplicedCopy.write(BinaryReader(input), output, plan.splices)
        return StripReport.of(plan.items, plan.warnings, options, orientationWritten = false)
    }

    // endregion Methods
}
