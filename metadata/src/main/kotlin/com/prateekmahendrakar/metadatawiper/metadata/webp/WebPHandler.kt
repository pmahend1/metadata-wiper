package com.prateekmahendrakar.metadatawiper.metadata.webp

import com.prateekmahendrakar.metadatawiper.metadata.FileFormat
import com.prateekmahendrakar.metadatawiper.metadata.FormatHandler
import com.prateekmahendrakar.metadatawiper.metadata.InspectionResult
import com.prateekmahendrakar.metadatawiper.metadata.MalformedFileException
import com.prateekmahendrakar.metadatawiper.metadata.MetadataCategory
import com.prateekmahendrakar.metadatawiper.metadata.MetadataItem
import com.prateekmahendrakar.metadatawiper.metadata.MetadataLabel
import com.prateekmahendrakar.metadatawiper.metadata.MetadataWarning
import com.prateekmahendrakar.metadatawiper.metadata.StripOptions
import com.prateekmahendrakar.metadatawiper.metadata.StripReport
import com.prateekmahendrakar.metadatawiper.metadata.io.BinaryReader
import com.prateekmahendrakar.metadatawiper.metadata.io.FileSpan
import com.prateekmahendrakar.metadatawiper.metadata.riff.RiffChunk
import com.prateekmahendrakar.metadatawiper.metadata.riff.RiffChunkReader
import com.prateekmahendrakar.metadatawiper.metadata.tiff.ExifBlockInspector
import com.prateekmahendrakar.metadatawiper.metadata.tiff.ExifInspection
import com.prateekmahendrakar.metadatawiper.metadata.tiff.MinimalExifWriter
import java.io.OutputStream
import java.nio.ByteBuffer
import java.nio.ByteOrder
import java.nio.channels.SeekableByteChannel

/*
 * Rewrites a WebP keeping the image and animation chunks and, by option, the ICC profile and a
 * minimal EXIF carrying orientation. EXIF, XMP and unknown chunks are dropped, the VP8X flags
 * are updated to match, and the RIFF size is recomputed. Image data is copied byte for byte.
 */
class WebPHandler : FormatHandler {

    // region State

    override val format = FileFormat.WebP

    private val copiedFourCcs = setOf(VP8X, ANIM, ANMF, ALPH, VP8, VP8L)

    private val frameFourCcs = setOf(ALPH, VP8, VP8L)

    private val firstChunkFourCcs = setOf(VP8X, VP8, VP8L)

    private companion object {
        const val RIFF = "RIFF"
        const val WEBP = "WEBP"
        const val VP8X = "VP8X"
        const val VP8 = "VP8 "
        const val VP8L = "VP8L"
        const val ANIM = "ANIM"
        const val ANMF = "ANMF"
        const val ALPH = "ALPH"
        const val ICCP = "ICCP"
        const val EXIF = "EXIF"
        const val XMP = "XMP "

        const val ICC_FLAG = 0x20
        const val EXIF_FLAG = 0x08
        const val XMP_FLAG = 0x04

        const val VP8X_DATA_LENGTH = 10L
        const val ANIM_DATA_LENGTH = 6L
        const val FRAME_HEADER_LENGTH = 16L
        const val CHUNK_HEADER_SIZE = 8L
        const val FORM_TYPE_SIZE = 4L
        const val MAX_RIFF_SIZE = 0xFFFFFFFFL
    }

    // endregion State

    // region Methods

    override fun inspect(input: SeekableByteChannel): InspectionResult {
        val reader = BinaryReader(input)
        val chunks = readChunks(reader)
        val warnings = mutableListOf<MetadataWarning>()
        return InspectionResult(format, findItems(reader, chunks, warnings), warnings)
    }

    /*
     * The whole file is parsed before the first byte is written, so a malformed file produces
     * no output. A simple (VP8 or VP8L only) file has no VP8X to flag an EXIF chunk with, so
     * orientation can only be kept for an extended file.
     */
    override fun strip(input: SeekableByteChannel,
                       output: OutputStream,
                       options: StripOptions): StripReport {
        val reader = BinaryReader(input)
        val chunks = readChunks(reader)
        val warnings = mutableListOf<MetadataWarning>()
        val items = findItems(reader, chunks, warnings)
        val isExtended = chunks.first().fourCc == VP8X
        val orientation = if (isExtended) keptOrientation(reader, chunks, options) else null
        val exif = orientation?.let { MinimalExifWriter.tiff(it) }

        val keptChunks = chunks.filter { it.fourCc in copiedFourCcs || (it.fourCc == ICCP && options.keepColorProfile) }
        val exifChunkSize = if (exif == null) 0L else CHUNK_HEADER_SIZE + exif.size
        val riffSize = FORM_TYPE_SIZE + keptChunks.sumOf { writtenSize(reader, it) } + exifChunkSize
        check(riffSize <= MAX_RIFF_SIZE) { "Stripped WebP is too large for RIFF ($riffSize bytes)" }

        output.write(RIFF.toByteArray(Charsets.US_ASCII))
        output.write(littleEndian(riffSize.toInt()))
        output.write(WEBP.toByteArray(Charsets.US_ASCII))
        for (chunk in keptChunks) {
            if (chunk.fourCc == VP8X) {
                writeExtendedHeader(reader, chunk, output, options, keepsExif = exif != null)
            } else {
                writeChunk(reader, chunk, output)
            }
        }
        // The container spec orders EXIF after the image data.
        if (exif != null) {
            output.write(EXIF.toByteArray(Charsets.US_ASCII))
            output.write(littleEndian(exif.size))
            output.write(exif)
        }

        return StripReport.of(items, warnings, options, orientationWritten = exif != null)
    }

    private fun readChunks(reader: BinaryReader): List<RiffChunk> {
        val chunks = RiffChunkReader(reader).read(WEBP)
        val first = chunks.first()
        if (first.fourCc !in firstChunkFourCcs) {
            throw MalformedFileException("WebP starts with a '${first.fourCc}' chunk instead of image data")
        }
        if (first.fourCc == VP8X && first.dataLength < VP8X_DATA_LENGTH) {
            throw MalformedFileException("WebP VP8X chunk is too short (${first.dataLength} bytes)")
        }
        return chunks
    }

    /*
     * The parts of a kept chunk's data that are written. The headers have a fixed size, and an
     * animation frame is a header followed by chunks of its own, which can be unknown ones.
     */
    private fun keptData(reader: BinaryReader,
                         chunk: RiffChunk): List<FileSpan> {
        val end = chunk.dataStart + chunk.dataLength
        return when (chunk.fourCc) {
            VP8X -> listOf(FileSpan(chunk.dataStart, chunk.dataStart + VP8X_DATA_LENGTH))
            ANIM -> listOf(FileSpan(chunk.dataStart, minOf(chunk.dataStart + ANIM_DATA_LENGTH, end)))
            ANMF -> listOf(FileSpan(chunk.dataStart, minOf(chunk.dataStart + FRAME_HEADER_LENGTH, end))) +
                    frameChunks(reader, chunk).filter { it.fourCc in frameFourCcs }.map { FileSpan(it.start, it.end) }
            else -> listOf(FileSpan(chunk.dataStart, end))
        }
    }

    private fun frameChunks(reader: BinaryReader,
                            frame: RiffChunk): List<RiffChunk> {
        val chunks = mutableListOf<RiffChunk>()
        RiffChunkReader(reader).forEachChunk(frame.dataStart + FRAME_HEADER_LENGTH, frame.dataStart + frame.dataLength) { chunks += it }
        return chunks
    }

    private fun writtenSize(reader: BinaryReader,
                            chunk: RiffChunk): Long {
        val length = keptData(reader, chunk).sumOf { it.length }
        return CHUNK_HEADER_SIZE + length + (length and 1)
    }

    private fun writeChunk(reader: BinaryReader,
                           chunk: RiffChunk,
                           output: OutputStream) {
        val kept = keptData(reader, chunk)
        val length = kept.sumOf { it.length }
        output.write(chunk.fourCc.toByteArray(Charsets.US_ASCII))
        output.write(littleEndian(length.toInt()))
        kept.forEach { reader.copyTo(output, it.start, it.end) }
        if (length and 1 == 1L) {
            output.write(0)
        }
    }

    private fun keptOrientation(reader: BinaryReader,
                                chunks: List<RiffChunk>,
                                options: StripOptions): Int? {
        val orientation = chunks.filter { it.fourCc == EXIF }
                                .firstNotNullOfOrNull { inspectExif(reader, it).orientation }
        return options.orientationToWrite(orientation)
    }

    private fun findItems(reader: BinaryReader,
                          chunks: List<RiffChunk>,
                          warnings: MutableList<MetadataWarning>): List<MetadataItem> {
        val items = mutableListOf<MetadataItem>()
        for (chunk in chunks) {
            when (chunk.fourCc) {
                in copiedFourCcs -> items += droppedFromKept(reader, chunk)
                ICCP -> items += MetadataItem(MetadataCategory.ColorProfile, MetadataLabel.ICC_PROFILE, byteSize = chunk.dataLength)
                XMP -> items += MetadataItem(MetadataCategory.Other, MetadataLabel.XMP, byteSize = chunk.dataLength)
                EXIF -> {
                    val exif = inspectExif(reader, chunk)
                    if (exif.isDamaged) {
                        warnings += ExifBlockInspector.DAMAGED_WARNING
                    }
                    items += exif.items
                }
                else -> items += MetadataItem(MetadataCategory.Other,
                                              MetadataLabel.UNKNOWN_CHUNK,
                                              chunk.fourCc.trim(),
                                              chunk.dataLength)
            }
        }

        val trailerSize = reader.size - chunks.last().end
        if (trailerSize > 0) {
            items += MetadataItem(MetadataCategory.EmbeddedMedia, MetadataLabel.TRAILING_DATA, byteSize = trailerSize)
        }
        return items
    }

    private fun droppedFromKept(reader: BinaryReader,
                                chunk: RiffChunk): List<MetadataItem> {
        if (chunk.fourCc == ANMF) {
            return frameChunks(reader, chunk).filter { it.fourCc !in frameFourCcs }
                                             .map { MetadataItem(MetadataCategory.Other, MetadataLabel.UNKNOWN_CHUNK, it.fourCc.trim(), it.dataLength) }
        }
        val dropped = chunk.dataLength - keptData(reader, chunk).sumOf { it.length }
        return if (dropped == 0L) emptyList() else listOf(MetadataItem(MetadataCategory.Other, MetadataLabel.LEFTOVER_DATA, byteSize = dropped))
    }

    private fun inspectExif(reader: BinaryReader,
                            chunk: RiffChunk): ExifInspection {
        return ExifBlockInspector.inspect(reader, chunk.dataStart, chunk.dataLength)
    }

    // XMP is always dropped; EXIF and ICC stay flagged only if their chunk is written.
    private fun writeExtendedHeader(reader: BinaryReader,
                                    chunk: RiffChunk,
                                    output: OutputStream,
                                    options: StripOptions,
                                    keepsExif: Boolean) {
        reader.seek(chunk.dataStart)
        var flags = reader.readU8() and XMP_FLAG.inv()
        if (keepsExif == false) {
            flags = flags and EXIF_FLAG.inv()
        }
        if (options.keepColorProfile == false) {
            flags = flags and ICC_FLAG.inv()
        }
        output.write(VP8X.toByteArray(Charsets.US_ASCII))
        output.write(littleEndian(VP8X_DATA_LENGTH.toInt()))
        output.write(flags)
        reader.copyTo(output, chunk.dataStart + 1, chunk.dataStart + VP8X_DATA_LENGTH)
    }

    private fun littleEndian(value: Int): ByteArray {
        return ByteBuffer.allocate(4).order(ByteOrder.LITTLE_ENDIAN).putInt(value).array()
    }

    // endregion Methods
}
