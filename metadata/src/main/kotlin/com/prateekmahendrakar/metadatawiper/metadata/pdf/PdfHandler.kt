package com.prateekmahendrakar.metadatawiper.metadata.pdf

import com.prateekmahendrakar.metadatawiper.metadata.FileFormat
import com.prateekmahendrakar.metadatawiper.metadata.FormatHandler
import com.prateekmahendrakar.metadatawiper.metadata.InspectionResult
import com.prateekmahendrakar.metadatawiper.metadata.MetadataWarning
import com.prateekmahendrakar.metadatawiper.metadata.MetadataWarningKind
import com.prateekmahendrakar.metadatawiper.metadata.StripOptions
import com.prateekmahendrakar.metadatawiper.metadata.StripReport
import java.io.OutputStream
import java.nio.channels.SeekableByteChannel

/*
 * Cleans PDFs by rewriting them in full (plans §3): only what the catalog reaches is written,
 * minus the metadata keys, so earlier revisions and /Info go too. Encrypted and signed files
 * are refused.
 */
class PdfHandler : FormatHandler {

    // region State

    override val format = FileFormat.Pdf

    // endregion State

    // region Methods

    override fun inspect(input: SeekableByteChannel): InspectionResult {
        val inspection = inspectDocument(input)
        return InspectionResult(format, inspection.items, pageCount = inspection.pageCount)
    }

    fun inspectDocument(input: SeekableByteChannel): PdfInspection = PdfMetadataReader(PdfDocumentReader(input).read()).read()

    // Planning reads every kept object, so a damaged file fails before anything is written.
    override fun strip(input: SeekableByteChannel,
                       output: OutputStream,
                       options: StripOptions): StripReport {
        val document = PdfDocumentReader(input).read()
        val plan = PdfStripPlanner(document).plan()
        val uncheckedImages = plan.uncheckedImageCount + PdfWriter(document, plan, options).write(output)
        val warnings = if (uncheckedImages > 0) {
            plan.warnings + MetadataWarning(MetadataWarningKind.ImageMetadataNotChecked, listOf(uncheckedImages.toString()))
        } else {
            plan.warnings
        }
        return StripReport.of(plan.items, warnings, options, orientationWritten = false)
    }

    // endregion Methods
}
