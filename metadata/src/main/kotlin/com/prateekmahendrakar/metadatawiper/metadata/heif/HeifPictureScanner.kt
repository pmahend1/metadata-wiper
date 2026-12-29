package com.prateekmahendrakar.metadatawiper.metadata.heif

import com.prateekmahendrakar.metadatawiper.metadata.MalformedFileException
import com.prateekmahendrakar.metadatawiper.metadata.MetadataCategory
import com.prateekmahendrakar.metadatawiper.metadata.MetadataItem
import com.prateekmahendrakar.metadatawiper.metadata.MetadataWarning
import com.prateekmahendrakar.metadatawiper.metadata.MetadataWarningKind
import com.prateekmahendrakar.metadatawiper.metadata.io.BinaryReader
import com.prateekmahendrakar.metadatawiper.metadata.io.BlankedRange
import com.prateekmahendrakar.metadatawiper.metadata.io.ByteArrayChannel
import com.prateekmahendrakar.metadatawiper.metadata.io.FileSpan
import com.prateekmahendrakar.metadatawiper.metadata.isobmff.Box
import com.prateekmahendrakar.metadatawiper.metadata.jpeg.JpegHandler
import com.prateekmahendrakar.metadatawiper.metadata.nal.DecoderConfiguration
import com.prateekmahendrakar.metadatawiper.metadata.nal.DecoderConfigurationScanner
import com.prateekmahendrakar.metadatawiper.metadata.nal.LengthPrefixedNalScanner
import com.prateekmahendrakar.metadatawiper.metadata.nal.SeiBlanker
import com.prateekmahendrakar.metadatawiper.metadata.nal.StreamUserData
import com.prateekmahendrakar.metadatawiper.metadata.nal.VideoCodec

/*
 * Finds metadata inside a HEIF file's pictures. HEVC and H.264 pictures can hold SEI user data
 * (x265 signs its settings there), which is blanked like a video's. JPEG items can hold EXIF
 * and comments, and other codecs their own fields: those are named in a warning instead.
 */
class HeifPictureScanner(private val reader: BinaryReader) {

    // region State

    private val userData = StreamUserData()
    private val blanker = SeiBlanker(userData)
    private val configurations = DecoderConfigurationScanner(reader, blanker)
    private val uncheckedTypes = linkedSetOf<String>()

    private val nalTypes = mapOf("hvc1" to VideoCodec.Hevc, "hvt1" to VideoCodec.Hevc, "avc1" to VideoCodec.H264)

    // Layered HEVC, VVC and JPEG 2000, which can hold user data or comments this doesn't read.
    private val unreadTypes = setOf("lhv1", "vvc1", "vvi1", "j2k1")

    // What a kept JPEG may hold: its colors and rotation are part of the picture.
    private val harmlessCategories = setOf(MetadataCategory.ColorProfile, MetadataCategory.Orientation)

    val blanked: List<BlankedRange>
        get() = blanker.blanked

    val warnings: List<MetadataWarning>
        get() = if (uncheckedTypes.isEmpty()) emptyList() else listOf(MetadataWarning(MetadataWarningKind.PictureDataNotChecked, uncheckedTypes.toList()))

    companion object {
        val configurationTypes = mapOf("hvcC" to VideoCodec.Hevc, "avcC" to VideoCodec.H264)

        private const val JPEG = "jpeg"
        private const val MAX_JPEG_SIZE = 16L * 1024 * 1024

        // What frameFormat needs is in a record's first bytes.
        private const val CONFIGURATION_START_SIZE = 32L
    }

    // endregion State

    // region Methods

    fun items(): List<MetadataItem> = userData.items()

    fun scanConfiguration(property: Box) {
        try {
            configurations.scan(configurationTypes.getValue(property.type), FileSpan(property.dataStart, property.end))
        } catch (_: MalformedFileException) {
            uncheckedTypes += property.type
        }
    }

    // [properties] are the item's own. Without a decoder configuration nothing can show the picture, so it isn't reported.
    fun scan(type: String,
             data: List<FileSpan>,
             properties: List<Box>) {
        val codec = nalTypes[type]
        val isChecked = when {
            data.isEmpty() || type in unreadTypes == false && type != JPEG && codec == null -> true
            type == JPEG -> isCleanJpeg(data)
            codec == null -> false
            else -> properties.firstOrNull { configurationTypes[it.type] == codec }?.let { scanUnits(codec, data, it) } ?: true
        }
        if (isChecked == false) {
            uncheckedTypes += type
        }
    }

    private fun scanUnits(codec: VideoCodec,
                          data: List<FileSpan>,
                          configuration: Box): Boolean {
        reader.seek(configuration.dataStart)
        val start = reader.readBytes(minOf(configuration.end - configuration.dataStart, CONFIGURATION_START_SIZE).toInt())
        val lengthSize = DecoderConfiguration.frameFormat(codec, start)?.lengthSize ?: return false
        return try {
            LengthPrefixedNalScanner(reader, codec, lengthSize, blanker).scan(data)
            true
        } catch (_: MalformedFileException) {
            false
        }
    }

    private fun isCleanJpeg(data: List<FileSpan>): Boolean {
        if (data.sumOf { it.length } > MAX_JPEG_SIZE) {
            return false
        }
        val bytes = data.fold(ByteArray(0)) { all, span ->
            reader.seek(span.start)
            all + reader.readBytes(span.length.toInt())
        }
        return try {
            JpegHandler().inspect(ByteArrayChannel(bytes)).items.all { it.category in harmlessCategories }
        } catch (_: MalformedFileException) {
            false
        }
    }

    // endregion Methods
}
