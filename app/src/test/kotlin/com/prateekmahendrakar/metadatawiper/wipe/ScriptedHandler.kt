package com.prateekmahendrakar.metadatawiper.wipe

import com.prateekmahendrakar.metadatawiper.metadata.FormatHandler
import com.prateekmahendrakar.metadatawiper.metadata.InspectionResult
import com.prateekmahendrakar.metadatawiper.metadata.StripOptions
import com.prateekmahendrakar.metadatawiper.metadata.StripReport
import java.io.OutputStream
import java.nio.channels.SeekableByteChannel

/* Stands in for a handler that goes wrong in one particular way. By default it's the real handler; each
   function replaces one step. The use case inspects the original first and the cleaned copy second. */
class ScriptedHandler(private val real: FormatHandler,
                      private val inspectOriginal: (SeekableByteChannel) -> InspectionResult = real::inspect,
                      private val stripTo: (SeekableByteChannel, OutputStream, StripOptions) -> StripReport = real::strip,
                      private val inspectCleaned: (SeekableByteChannel) -> InspectionResult = real::inspect) : FormatHandler {

    // region State

    private var inspections = 0

    override val format = real.format

    // endregion State

    // region Methods

    override fun inspect(input: SeekableByteChannel): InspectionResult {
        inspections++
        return if (inspections == 1) inspectOriginal(input) else inspectCleaned(input)
    }

    override fun strip(input: SeekableByteChannel,
                       output: OutputStream,
                       options: StripOptions): StripReport = stripTo(input, output, options)

    // endregion Methods
}
