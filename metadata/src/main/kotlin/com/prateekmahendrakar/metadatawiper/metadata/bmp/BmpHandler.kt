package com.prateekmahendrakar.metadatawiper.metadata.bmp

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
import com.prateekmahendrakar.metadatawiper.metadata.io.BlankedCopy
import com.prateekmahendrakar.metadatawiper.metadata.io.BlankedRange
import com.prateekmahendrakar.metadatawiper.metadata.io.FileSpan
import java.io.OutputStream
import java.nio.ByteBuffer
import java.nio.ByteOrder
import java.nio.channels.SeekableByteChannel
import kotlin.math.abs

/*
 * BMP has no metadata segment. What's worth removing is a V5 header's color profile and data
 * after the image. A linked profile is a file path that can name the user (C:\Users\<name>\…),
 * and an embedded one goes when the options say so. Either way the profile bytes are zeroed in
 * place and the color space set to sRGB, so no offset moves. Data after the image is cut off and
 * the header's file size corrected, unless it's all zeros: some editors pad the end.
 */
class BmpHandler : FormatHandler {

    // region State

    override val format = FileFormat.Bmp

    // BITMAPCOREHEADER, BITMAPINFOHEADER and its V2–V5 successors.
    private val infoHeaderSizes = setOf(12L, 40L, 52L, 56L, 108L, 124L)

    // Only these store rows uncompressed, so only for these can the pixel data size be computed.
    private val uncompressedCompressions = setOf(BI_RGB, BI_BITFIELDS, BI_ALPHABITFIELDS)

    private companion object {
        const val FILE_HEADER_SIZE = 14L
        const val CORE_HEADER_SIZE = 12L
        const val V5_HEADER_SIZE = 124L
        const val MIN_FILE_SIZE = FILE_HEADER_SIZE + 4
        const val FILE_SIZE_POSITION = 2L
        const val PIXEL_OFFSET_POSITION = 10L
        const val IMAGE_FIELDS_POSITION = FILE_HEADER_SIZE + 4
        const val PLANES_FIELD = 2L

        const val INFO_HEADER_SIZE = 40L
        const val CORE_BIT_COUNT_POSITION = FILE_HEADER_SIZE + 10
        const val BIT_COUNT_POSITION = FILE_HEADER_SIZE + 14
        const val COLORS_USED_POSITION = FILE_HEADER_SIZE + 32
        const val CORE_COLOR_SIZE = 3
        const val COLOR_SIZE = 4
        const val MAX_PALETTE_BITS = 8

        const val CS_TYPE_POSITION = FILE_HEADER_SIZE + 56
        const val PROFILE_DATA_POSITION = FILE_HEADER_SIZE + 112

        const val LCS_SRGB = 0x73524742L          // 'sRGB'
        const val PROFILE_LINKED = 0x4C494E4BL    // 'LINK'
        const val PROFILE_EMBEDDED = 0x4D424544L  // 'MBED'

        const val BI_RGB = 0L
        const val BI_BITFIELDS = 3L
        const val BI_ALPHABITFIELDS = 6L

        const val MAX_PATH_LENGTH = 260

        // The color masks after a plain info header; later headers have them inside.
        private val maskSizes = mapOf(BI_BITFIELDS to 12L, BI_ALPHABITFIELDS to 16L)
    }

    // endregion State

    // region Methods

    override fun inspect(input: SeekableByteChannel): InspectionResult {
        val reader = BinaryReader(input)
        return InspectionResult(format, findItems(reader, readLayout(reader)))
    }

    override fun strip(input: SeekableByteChannel,
                       output: OutputStream,
                       options: StripOptions): StripReport {
        val reader = BinaryReader(input)
        val layout = readLayout(reader)
        val items = findItems(reader, layout)
        val outputLength = layout.trailing?.start ?: reader.size

        val blanked = layout.gaps.map { BlankedRange(it) }.toMutableList()
        if (layout.trailing != null) {
            blanked += field(FILE_SIZE_POSITION, outputLength)
        }
        val profile = layout.profile
        if (profile != null && (profile.isLinked || options.keepColorProfile == false)) {
            blanked += field(CS_TYPE_POSITION, LCS_SRGB)
            blanked += BlankedRange(FileSpan(profile.start, profile.start + profile.length))
        }
        BlankedCopy.write(reader, output, blanked.sortedBy { it.span.start }, outputLength)

        return StripReport.of(items, emptyList(), options, orientationWritten = false)
    }

    // A little-endian 32-bit header field with a new value.
    private fun field(position: Long,
                      value: Long): BlankedRange {
        val bytes = ByteBuffer.allocate(4).order(ByteOrder.LITTLE_ENDIAN).putInt(value.toInt()).array()
        return BlankedRange(FileSpan(position, position + bytes.size), bytes)
    }

    private fun findItems(reader: BinaryReader,
                          layout: BmpLayout): List<MetadataItem> {
        val items = mutableListOf<MetadataItem>()
        layout.profile?.let { items += profileItem(reader, it) }
        if (layout.gaps.isNotEmpty()) {
            items += MetadataItem(MetadataCategory.Other, MetadataLabel.LEFTOVER_DATA, byteSize = layout.gaps.sumOf { it.length })
        }
        layout.trailing?.let { items += MetadataItem(MetadataCategory.EmbeddedMedia, MetadataLabel.TRAILING_DATA, byteSize = it.length) }
        return items
    }

    private fun profileItem(reader: BinaryReader,
                            profile: BmpProfile): MetadataItem {
        if (profile.isLinked) {
            return MetadataItem(MetadataCategory.People,
                                MetadataLabel.LINKED_PROFILE_PATH,
                                readPath(reader, profile),
                                profile.length)
        }
        return MetadataItem(MetadataCategory.ColorProfile, MetadataLabel.ICC_PROFILE, byteSize = profile.length)
    }

    /*
     * Checks the headers and that the pixel data is all there, then finds the V5 profile and
     * what follows the image. The size check is what turns a truncated BMP into
     * MalformedFileException instead of a "clean" copy of half a picture.
     */
    private fun readLayout(reader: BinaryReader): BmpLayout {
        reader.byteOrder = ByteOrder.LITTLE_ENDIAN
        reader.seek(0)
        if (reader.size < MIN_FILE_SIZE || reader.readAscii(2) != "BM") {
            throw MalformedFileException("BMP doesn't start with a BM signature")
        }
        reader.seek(PIXEL_OFFSET_POSITION)
        val pixelOffset = reader.readU32()
        val headerSize = reader.readU32()
        if (headerSize !in infoHeaderSizes) {
            throw MalformedFileException("BMP has an unknown info header size $headerSize")
        }
        reader.requireRemaining(headerSize - 4)
        if (pixelOffset < FILE_HEADER_SIZE + headerSize) {
            throw MalformedFileException("BMP pixel data starts inside its headers")
        }
        val pixelEnd = pixelOffset + pixelDataSize(reader, headerSize)
        if (pixelEnd > reader.size) {
            throw MalformedFileException("BMP pixel data is truncated")
        }

        // A profile can sit on either side of the pixels.
        val profile = readProfile(reader, headerSize)
        val imageEnd = maxOf(pixelEnd, profile?.let { it.start + it.length } ?: 0L)
        val trailing = FileSpan(imageEnd, reader.size)
        return BmpLayout(profile, gaps(reader, headersEnd(reader, headerSize), FileSpan(pixelOffset, pixelEnd), profile), if (BlankedRange(trailing).isAlreadyBlank(reader)) null else trailing)
    }

    private fun gaps(reader: BinaryReader,
                     headersEnd: Long,
                     pixels: FileSpan,
                     profile: BmpProfile?): List<FileSpan> {
        val used = listOfNotNull(FileSpan(0, headersEnd), pixels, profile?.let { FileSpan(it.start, it.start + it.length) })
        return FileSpan.merged(used).zipWithNext { previous, next -> FileSpan(previous.end, next.start) }
                                    .filter { BlankedRange(it).isAlreadyBlank(reader) == false }
    }

    // Where the color masks and palette after the info header end. A palette counts as full size, because some headers understate it.
    private fun headersEnd(reader: BinaryReader,
                           headerSize: Long): Long {
        val end = FILE_HEADER_SIZE + headerSize
        if (headerSize == CORE_HEADER_SIZE) {
            reader.seek(CORE_BIT_COUNT_POSITION)
            return end + paletteColors(reader.readU16()) * CORE_COLOR_SIZE
        }
        reader.seek(BIT_COUNT_POSITION)
        val bitsPerPixel = reader.readU16()
        val compression = reader.readU32()
        reader.seek(COLORS_USED_POSITION)
        val colors = maxOf(reader.readU32(), paletteColors(bitsPerPixel))
        val masks = if (headerSize == INFO_HEADER_SIZE) maskSizes[compression] ?: 0L else 0L
        return end + masks + colors * COLOR_SIZE
    }

    private fun paletteColors(bitsPerPixel: Int): Long = if (bitsPerPixel <= MAX_PALETTE_BITS) 1L shl bitsPerPixel else 0L

    private fun readProfile(reader: BinaryReader,
                            headerSize: Long): BmpProfile? {
        if (headerSize < V5_HEADER_SIZE) {
            return null
        }
        reader.seek(CS_TYPE_POSITION)
        val csType = reader.readU32()
        if (csType != PROFILE_LINKED && csType != PROFILE_EMBEDDED) {
            return null
        }

        // The profile offset is relative to the info header, and must point past it.
        reader.seek(PROFILE_DATA_POSITION)
        val profileOffset = reader.readU32()
        val profileLength = reader.readU32()
        val profileStart = FILE_HEADER_SIZE + profileOffset
        if (profileOffset < headerSize || profileStart + profileLength > reader.size) {
            throw MalformedFileException("BMP color profile at $profileOffset (+$profileLength bytes) is outside the file")
        }
        return BmpProfile(csType == PROFILE_LINKED, profileStart, profileLength)
    }

    private fun pixelDataSize(reader: BinaryReader,
                              headerSize: Long): Long {
        val width: Long
        val height: Long
        val bitsPerPixel: Int
        var compression = BI_RGB
        var imageSize = 0L
        reader.seek(IMAGE_FIELDS_POSITION)
        if (headerSize == CORE_HEADER_SIZE) {
            width = reader.readU16().toLong()
            height = reader.readU16().toLong()
            reader.skip(PLANES_FIELD)
            bitsPerPixel = reader.readU16()
        } else {
            width = reader.readS32().toLong()
            // Negative height means rows are stored top-down.
            height = abs(reader.readS32().toLong())
            reader.skip(PLANES_FIELD)
            bitsPerPixel = reader.readU16()
            compression = reader.readU32()
            imageSize = reader.readU32()
        }

        if (compression !in uncompressedCompressions) {
            if (imageSize == 0L) {
                throw UnsupportedFileException(UnsupportedReason.NotYetSupported, "BMP doesn't say where its compressed pixel data ends")
            }
            return imageSize
        }
        if (width <= 0 || height == 0L || bitsPerPixel == 0) {
            throw MalformedFileException("BMP has invalid dimensions or bit depth")
        }
        val rowSize = (bitsPerPixel * width + 31) / 32 * 4
        return rowSize * height
    }

    private fun readPath(reader: BinaryReader,
                         profile: BmpProfile): String {
        reader.seek(profile.start)
        val bytes = reader.readBytes(minOf(profile.length, MAX_PATH_LENGTH.toLong()).toInt())
        val terminator = bytes.indexOf(0).let { if (it == -1) bytes.size else it }
        return String(bytes, 0, terminator, Charsets.ISO_8859_1)
    }

    // endregion Methods
}
