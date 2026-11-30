package com.prateekmahendrakar.metadatawiper.metadata.pdf

import com.prateekmahendrakar.metadatawiper.metadata.FileFormat
import com.prateekmahendrakar.metadatawiper.metadata.FormatHandler
import com.prateekmahendrakar.metadatawiper.metadata.InspectionResult
import com.prateekmahendrakar.metadatawiper.metadata.StripOptions
import com.prateekmahendrakar.metadatawiper.metadata.StripReport
import com.prateekmahendrakar.metadatawiper.metadata.UnsupportedFileException
import com.prateekmahendrakar.metadatawiper.metadata.UnsupportedReason
import java.io.OutputStream
import java.nio.channels.SeekableByteChannel

// Reads PDFs. Cleaning needs the full rewrite, which isn't written yet, so the app doesn't register this handler.
class PdfHandler : FormatHandler {

    // region State

    override val format = FileFormat.Pdf

    // endregion State

    // region Methods

    override fun inspect(input: SeekableByteChannel): InspectionResult = InspectionResult(format, inspectDocument(input).items)

    fun inspectDocument(input: SeekableByteChannel): PdfInspection = PdfMetadataReader(PdfDocumentReader(input).read()).read()

    override fun strip(input: SeekableByteChannel,
                       output: OutputStream,
                       options: StripOptions): StripReport {
        throw UnsupportedFileException(UnsupportedReason.NotYetSupported, "PDF cleaning isn't available yet")
    }

    // endregion Methods
}
