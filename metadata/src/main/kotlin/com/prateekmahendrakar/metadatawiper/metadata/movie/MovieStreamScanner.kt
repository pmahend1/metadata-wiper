package com.prateekmahendrakar.metadatawiper.metadata.movie

import com.prateekmahendrakar.metadatawiper.metadata.MalformedFileException
import com.prateekmahendrakar.metadatawiper.metadata.MetadataItem
import com.prateekmahendrakar.metadatawiper.metadata.MetadataWarning
import com.prateekmahendrakar.metadatawiper.metadata.MetadataWarningKind
import com.prateekmahendrakar.metadatawiper.metadata.UnsupportedFileException
import com.prateekmahendrakar.metadatawiper.metadata.UnsupportedReason
import com.prateekmahendrakar.metadatawiper.metadata.io.BinaryReader
import com.prateekmahendrakar.metadatawiper.metadata.io.BlankedRange
import com.prateekmahendrakar.metadatawiper.metadata.io.FileSpan
import com.prateekmahendrakar.metadatawiper.metadata.isobmff.Box
import com.prateekmahendrakar.metadatawiper.metadata.nal.DecoderConfigurationScanner
import com.prateekmahendrakar.metadatawiper.metadata.nal.LengthPrefixedNalScanner
import com.prateekmahendrakar.metadatawiper.metadata.nal.SeiBlanker
import com.prateekmahendrakar.metadatawiper.metadata.nal.StreamUserData
import com.prateekmahendrakar.metadatawiper.metadata.nal.VideoCodec

/*
 * Finds SEI user data inside the samples of H.264 and HEVC video tracks: Sony XAVC and some
 * Panasonic cameras write the recording date and GPS there, which no box holds. Every sample is
 * walked, which reads only the NAL headers. The blanked ranges are inside kept samples, so they
 * are kept apart from the planner's other ranges, which must never touch a sample. The decoder
 * configuration can hold the same user data. A track in any other format that could hold
 * metadata is noted as unchecked.
 */
class MovieStreamScanner(private val reader: BinaryReader,
                         private val entryReader: VisualSampleEntryReader) {

    // region State

    private val userData = StreamUserData()
    private val blanker = SeiBlanker(userData)
    private val configurations = DecoderConfigurationScanner(reader, blanker)
    private val unchecked = linkedSetOf<String>()

    private val formats = mapOf("avc1" to VideoCodec.H264, "avc2" to VideoCodec.H264, "avc3" to VideoCodec.H264,
                                "avc4" to VideoCodec.H264, "dva1" to VideoCodec.H264, "dvav" to VideoCodec.H264,
                                "hvc1" to VideoCodec.Hevc, "hev1" to VideoCodec.Hevc, "dvh1" to VideoCodec.Hevc,
                                "dvhe" to VideoCodec.Hevc)

    // Raw pixels, and codecs whose frames have no place for text or tags. ProRes names its encoder, in 4 letters.
    private val formatsWithoutUserData = setOf("vp08", "vp09", "av01", "FFV1", "raw ", "rle ", "2vuy", "yuv2", "yuvs", "v210", "v216",
                                               "v308", "v408", "v410", "b16g", "b48r", "b64a",
                                               "apco", "apcs", "apcn", "apch", "ap4h", "ap4x")

    val blanked: List<BlankedRange>
        get() = blanker.blanked

    val warnings: List<MetadataWarning>
        get() = if (unchecked.isEmpty()) emptyList() else listOf(MetadataWarning(MetadataWarningKind.VideoStreamNotChecked, unchecked.toList()))

    private companion object {
        const val AVC_CONFIG = "avcC"
        const val HEVC_CONFIG = "hvcC"
    }

    // endregion State

    // region Methods

    fun scan(track: MovieTrack,
             chunks: List<FileSpan>) {
        val format = format(track) ?: return
        val scanner = LengthPrefixedNalScanner(reader, format.codec, format.lengthSize, blanker)
        chunks.forEach { scanner.scan(it) }
    }

    fun items(): List<MetadataItem> = userData.items()

    /*
     * Null when the track isn't H.264 or HEVC, or has no decoder configuration to say how its
     * samples split into NAL units. Unless its codec has no place for metadata, it's noted as
     * unchecked then. A track mixing formats can't be split reliably, so it fails.
     */
    private fun format(track: MovieTrack): VideoStreamFormat? {
        val entries = track.sampleEntries.filter { it.type in formats }
        if (entries.isEmpty()) {
            unchecked += track.sampleEntries.map { it.type }.filter { it !in formatsWithoutUserData }.map { it.trim() }
            return null
        }
        if (entries.size != track.sampleEntries.size) {
            throw UnsupportedFileException(UnsupportedReason.NotYetSupported, "Video track ${track.id} mixes sample formats")
        }
        val found = entries.map { entry -> readFormat(entry, formats.getValue(entry.type)) }
        if (found.any { it == null }) {
            unchecked += formats.getValue(entries.first().type).displayName
            return null
        }
        val distinct = found.toSet()
        if (distinct.size != 1) {
            throw UnsupportedFileException(UnsupportedReason.NotYetSupported, "Video track ${track.id} changes its NAL length size")
        }
        return distinct.single()
    }

    private fun readFormat(entry: Box,
                           codec: VideoCodec): VideoStreamFormat? {
        val configType = if (codec == VideoCodec.H264) AVC_CONFIG else HEVC_CONFIG
        val config = entryReader.children(entry).firstOrNull { it.type == configType } ?: return null
        if (config.end - config.dataStart <= codec.lengthSizeOffset) {
            throw MalformedFileException("'$configType' box at offset ${config.start} is too short")
        }
        reader.seek(config.dataStart + codec.lengthSizeOffset)
        val lengthSize = (reader.readU8() and 0x03) + 1
        if (lengthSize !in LengthPrefixedNalScanner.lengthSizes) {
            throw MalformedFileException("'$configType' box at offset ${config.start} gives NAL lengths of $lengthSize bytes")
        }
        configurations.scan(codec, FileSpan(config.dataStart, config.end))
        return VideoStreamFormat(codec, lengthSize)
    }

    // endregion Methods
}
