package com.prateekmahendrakar.metadatawiper.metadata.jpeg

import com.prateekmahendrakar.metadatawiper.metadata.FileFormat
import com.prateekmahendrakar.metadatawiper.metadata.FormatHandler
import com.prateekmahendrakar.metadatawiper.metadata.InspectionResult
import com.prateekmahendrakar.metadatawiper.metadata.MetadataCategory
import com.prateekmahendrakar.metadatawiper.metadata.MetadataItem
import com.prateekmahendrakar.metadatawiper.metadata.MetadataLabel
import com.prateekmahendrakar.metadatawiper.metadata.MetadataWarning
import com.prateekmahendrakar.metadatawiper.metadata.StripOptions
import com.prateekmahendrakar.metadatawiper.metadata.StripReport
import com.prateekmahendrakar.metadatawiper.metadata.io.BinaryReader
import com.prateekmahendrakar.metadatawiper.metadata.tiff.ExifBlockInspector
import com.prateekmahendrakar.metadatawiper.metadata.tiff.ExifInspection
import com.prateekmahendrakar.metadatawiper.metadata.tiff.MinimalExifWriter
import java.io.OutputStream
import java.nio.channels.SeekableByteChannel

/*
 * Rewrites a JPEG keeping only what decoding needs (frame, tables, scans, JFIF without its
 * thumbnail, Adobe APP14) plus, by option, the ICC profile and a minimal EXIF carrying
 * orientation. Everything else, including data after EOI, is dropped. Scan data is copied
 * byte for byte, so the image itself is never re-encoded.
 */
class JpegHandler : FormatHandler {

    // region State

    override val format = FileFormat.Jpeg

    private val segmentLabels = mapOf(JpegSegmentKind.Xmp to MetadataLabel.XMP,
                                      JpegSegmentKind.ExtendedXmp to MetadataLabel.EXTENDED_XMP,
                                      JpegSegmentKind.MultiPicture to MetadataLabel.MULTI_PICTURE_INDEX,
                                      JpegSegmentKind.FlashPix to MetadataLabel.FLASHPIX_DATA,
                                      JpegSegmentKind.Photoshop to MetadataLabel.IPTC_PHOTOSHOP,
                                      JpegSegmentKind.OtherApplication to MetadataLabel.APPLICATION_SEGMENT)

    private val copiedKinds = setOf(JpegSegmentKind.StartOfImage,
                                    JpegSegmentKind.Frame,
                                    JpegSegmentKind.Table,
                                    JpegSegmentKind.Scan,
                                    JpegSegmentKind.EndOfImage)

    private companion object {
        const val ICC_CHUNK_HEADER_SIZE = 14L
        const val JFIF_FIXED_PAYLOAD = 14

        // Adobe's name, version, flags and color transform. Nothing is defined after them.
        const val ADOBE_FIXED_PAYLOAD = 12

        const val JFIF_THUMBNAIL_WIDTH = 12
        const val JFIF_THUMBNAIL_HEIGHT = 13
        const val MAX_COMMENT_LENGTH = 200
        const val MAX_PAYLOAD_LENGTH = 0xFFFF - 2
    }

    // endregion State

    // region Methods

    override fun inspect(input: SeekableByteChannel): InspectionResult {
        val reader = BinaryReader(input)
        val segments = JpegSegmentReader(reader).read()
        val warnings = mutableListOf<MetadataWarning>()
        return InspectionResult(format, findItems(reader, segments, warnings), warnings)
    }

    /*
     * Only the segments before the image data, for a JPEG stored inside another file (a PDF's
     * images). Data after EOI isn't looked for: it belongs to the container, and finding EOI
     * means reading the whole scan.
     */
    fun inspectHeaders(input: SeekableByteChannel): InspectionResult {
        val reader = BinaryReader(input)
        val segments = JpegSegmentReader(reader).readHeaders()
        val warnings = mutableListOf<MetadataWarning>()
        return InspectionResult(format, findItems(reader, segments, warnings, includeTrailingData = false), warnings)
    }

    // The whole file is parsed before the first byte is written, so a malformed file produces no output.
    override fun strip(input: SeekableByteChannel,
                       output: OutputStream,
                       options: StripOptions): StripReport {
        val reader = BinaryReader(input)
        val segments = JpegSegmentReader(reader).read()
        return writeSegments(reader, segments, output, options, includeTrailingData = true)
    }

    /*
     * For a JPEG inside another file whose image data can't be parsed to its end (a PDF image
     * cut short): the segments before the first scan are cleaned as strip does, and everything
     * from the end of the scan header on is copied as it is. Nothing is written when the
     * headers can't be parsed.
     */
    fun stripHeaders(input: SeekableByteChannel,
                     output: OutputStream,
                     options: StripOptions): StripReport {
        val reader = BinaryReader(input)
        val segments = JpegSegmentReader(reader).readHeaders()
        val report = writeSegments(reader, segments, output, options, includeTrailingData = false)
        reader.copyTo(output, segments.last().end, reader.size)
        return report
    }

    private fun writeSegments(reader: BinaryReader,
                              segments: List<JpegSegment>,
                              output: OutputStream,
                              options: StripOptions,
                              includeTrailingData: Boolean): StripReport {
        val warnings = mutableListOf<MetadataWarning>()
        val items = findItems(reader, segments, warnings, includeTrailingData)
        val orientation = keptOrientation(reader, segments, options)

        val firstExif = segments.firstOrNull { it.kind == JpegSegmentKind.Exif }
        for (segment in segments) {
            when {
                segment.kind in copiedKinds -> reader.copyTo(output, segment.start, segment.end)
                segment.kind == JpegSegmentKind.IccProfile && options.keepColorProfile -> reader.copyTo(output,
                                                                                                        segment.start,
                                                                                                        segment.end)
                segment.kind == JpegSegmentKind.Jfif -> writeSegment(output,
                                                                     segment.marker,
                                                                     jfifWithoutThumbnail(reader, segment))
                segment.kind == JpegSegmentKind.Adobe -> writeSegment(output, segment.marker, readPayload(reader, segment, ADOBE_FIXED_PAYLOAD))
                segment == firstExif && orientation != null -> writeSegment(output,
                                                                            JpegMarker.APP1,
                                                                            MinimalExifWriter.jpegApp1Payload(orientation))
            }
        }

        return StripReport.of(items, warnings, options, orientationWritten = orientation != null)
    }

    private fun keptOrientation(reader: BinaryReader,
                                segments: List<JpegSegment>,
                                options: StripOptions): Int? {
        val orientation = segments.filter { it.kind == JpegSegmentKind.Exif }
                                  .firstNotNullOfOrNull { inspectExif(reader, it).orientation }
        return options.orientationToWrite(orientation)
    }

    private fun findItems(reader: BinaryReader,
                          segments: List<JpegSegment>,
                          warnings: MutableList<MetadataWarning>,
                          includeTrailingData: Boolean = true): List<MetadataItem> {
        val items = mutableListOf<MetadataItem>()
        val iccSegments = segments.filter { it.kind == JpegSegmentKind.IccProfile }
        for (segment in segments) {
            when (segment.kind) {
                JpegSegmentKind.Exif -> {
                    val exif = inspectExif(reader, segment)
                    if (exif.isDamaged) {
                        warnings += ExifBlockInspector.DAMAGED_WARNING
                    }
                    items += exif.items
                }
                JpegSegmentKind.Jfif -> items += jfifThumbnailItems(reader, segment)
                JpegSegmentKind.Adobe -> if (segment.payloadLength > ADOBE_FIXED_PAYLOAD) {
                    items += MetadataItem(MetadataCategory.Other,
                                          MetadataLabel.APPLICATION_SEGMENT,
                                          applicationName(segment),
                                          segment.payloadLength - ADOBE_FIXED_PAYLOAD)
                }
                JpegSegmentKind.JfifExtension -> items += MetadataItem(MetadataCategory.Thumbnail,
                                                                       MetadataLabel.JFIF_EXTENSION_THUMBNAIL,
                                                                       byteSize = segment.payloadLength)
                JpegSegmentKind.Comment -> items += MetadataItem(MetadataCategory.Other,
                                                                 MetadataLabel.COMMENT,
                                                                 readComment(reader, segment),
                                                                 segment.payloadLength)
                // A profile is split across several APP2 segments but is one thing to the user.
                JpegSegmentKind.IccProfile -> if (segment == iccSegments.first()) {
                    items += MetadataItem(MetadataCategory.ColorProfile,
                                          MetadataLabel.ICC_PROFILE,
                                          byteSize = iccSegments.sumOf { it.payloadLength - ICC_CHUNK_HEADER_SIZE })
                }
                else -> {
                    val label = segmentLabels[segment.kind] ?: continue
                    val category =
                        if (segment.kind == JpegSegmentKind.MultiPicture) MetadataCategory.EmbeddedMedia else MetadataCategory.Other
                    val detail = if (segment.kind == JpegSegmentKind.OtherApplication) applicationName(segment) else ""
                    items += MetadataItem(category, label, detail, segment.payloadLength)
                }
            }
        }

        val trailerSize = reader.size - segments.last().end
        if (includeTrailingData && trailerSize > 0) {
            items += MetadataItem(MetadataCategory.EmbeddedMedia, MetadataLabel.TRAILING_DATA, byteSize = trailerSize)
        }
        return items
    }

    private fun inspectExif(reader: BinaryReader,
                            segment: JpegSegment): ExifInspection {
        return ExifBlockInspector.inspect(reader, segment.payloadStart, segment.payloadLength)
    }

    private fun jfifThumbnailItems(reader: BinaryReader,
                                   segment: JpegSegment): List<MetadataItem> {
        val thumbnailSize = segment.payloadLength - JFIF_FIXED_PAYLOAD
        if (thumbnailSize == 0L) {
            return emptyList()
        }
        val header = readPayload(reader, segment, JFIF_FIXED_PAYLOAD)
        val width = header[JFIF_THUMBNAIL_WIDTH].toInt() and 0xFF
        val height = header[JFIF_THUMBNAIL_HEIGHT].toInt() and 0xFF
        return listOf(MetadataItem(MetadataCategory.Thumbnail, MetadataLabel.JFIF_THUMBNAIL, "${width}×$height", thumbnailSize))
    }

    // Density and version stay; the thumbnail dimensions are zeroed and its pixels dropped.
    private fun jfifWithoutThumbnail(reader: BinaryReader,
                                     segment: JpegSegment): ByteArray {
        val payload = readPayload(reader, segment, JFIF_FIXED_PAYLOAD)
        payload[JFIF_THUMBNAIL_WIDTH] = 0
        payload[JFIF_THUMBNAIL_HEIGHT] = 0
        return payload
    }

    private fun readComment(reader: BinaryReader,
                            segment: JpegSegment): String {
        val bytes = readPayload(reader, segment, minOf(segment.payloadLength, MAX_COMMENT_LENGTH.toLong()).toInt())
        return String(bytes, Charsets.UTF_8).trim { it.isWhitespace() || it == '\u0000' }
    }

    private fun applicationName(segment: JpegSegment): String = "APP${segment.marker - JpegMarker.APP0}"

    private fun readPayload(reader: BinaryReader,
                            segment: JpegSegment,
                            count: Int): ByteArray {
        reader.seek(segment.payloadStart)
        return reader.readBytes(count)
    }

    private fun writeSegment(output: OutputStream,
                             marker: Int,
                             payload: ByteArray) {
        check(payload.size <= MAX_PAYLOAD_LENGTH) { "JPEG segment payload is too large (${payload.size} bytes)" }
        val length = payload.size + 2
        output.write(JpegMarker.PREFIX)
        output.write(marker)
        output.write(length shr 8)
        output.write(length and 0xFF)
        output.write(payload)
    }

    // endregion Methods
}
