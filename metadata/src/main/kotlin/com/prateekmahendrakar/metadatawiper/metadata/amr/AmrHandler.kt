package com.prateekmahendrakar.metadatawiper.metadata.amr

import com.prateekmahendrakar.metadatawiper.metadata.FileFormat
import com.prateekmahendrakar.metadatawiper.metadata.FormatHandler
import com.prateekmahendrakar.metadatawiper.metadata.InspectionResult
import com.prateekmahendrakar.metadatawiper.metadata.MalformedFileException
import com.prateekmahendrakar.metadatawiper.metadata.MetadataCategory
import com.prateekmahendrakar.metadatawiper.metadata.MetadataItem
import com.prateekmahendrakar.metadatawiper.metadata.MetadataLabel
import com.prateekmahendrakar.metadatawiper.metadata.StripOptions
import com.prateekmahendrakar.metadatawiper.metadata.StripReport
import com.prateekmahendrakar.metadatawiper.metadata.UnsupportedFileException
import com.prateekmahendrakar.metadatawiper.metadata.UnsupportedReason
import com.prateekmahendrakar.metadatawiper.metadata.io.BinaryReader
import java.io.OutputStream
import java.nio.channels.SeekableByteChannel

/*
 * AMR and AMR-WB have no metadata: a magic line, then audio frames. The only thing to find is
 * data appended after the last frame, which a strip cuts. Multichannel files have a different
 * frame layout and are refused.
 */
class AmrHandler(override val format: FileFormat) : FormatHandler {

    // region State

    private val magic = if (format == FileFormat.AmrWb) "#!AMR-WB\n" else "#!AMR\n"
    private val multichannelMagic = if (format == FileFormat.AmrWb) "#!AMR-WB_MC1.0\n" else "#!AMR_MC1.0\n"

    // endregion State

    init {
        require(format == FileFormat.Amr || format == FileFormat.AmrWb) { "AmrHandler doesn't handle $format" }
    }

    // region Methods

    override fun inspect(input: SeekableByteChannel): InspectionResult {
        val reader = BinaryReader(input)
        return InspectionResult(format, items(reader, audioEnd(reader)))
    }

    override fun strip(input: SeekableByteChannel,
                       output: OutputStream,
                       options: StripOptions): StripReport {
        val reader = BinaryReader(input)
        val audioEnd = audioEnd(reader)
        val items = items(reader, audioEnd)
        reader.copyTo(output, 0, audioEnd)
        return StripReport.of(items, emptyList(), options, orientationWritten = false)
    }

    private fun audioEnd(reader: BinaryReader): Long {
        if (startsWith(reader, multichannelMagic)) {
            throw UnsupportedFileException(UnsupportedReason.NotYetSupported, "Multichannel AMR isn't supported")
        }
        if (startsWith(reader, magic) == false) {
            throw MalformedFileException("No $format header")
        }
        return AmrFrameWalker(reader, isWideband = format == FileFormat.AmrWb).audioEnd(magic.length.toLong())
    }

    private fun items(reader: BinaryReader,
                      audioEnd: Long): List<MetadataItem> {
        if (audioEnd == reader.size) {
            return emptyList()
        }
        return listOf(MetadataItem(MetadataCategory.EmbeddedMedia, MetadataLabel.AFTER_AUDIO, byteSize = reader.size - audioEnd))
    }

    private fun startsWith(reader: BinaryReader,
                           text: String): Boolean {
        if (reader.size < text.length) {
            return false
        }
        reader.seek(0)
        return reader.readAscii(text.length) == text
    }

    // endregion Methods
}
