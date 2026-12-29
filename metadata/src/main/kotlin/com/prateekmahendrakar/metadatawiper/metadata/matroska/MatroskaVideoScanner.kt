package com.prateekmahendrakar.metadatawiper.metadata.matroska

import com.prateekmahendrakar.metadatawiper.metadata.MalformedFileException
import com.prateekmahendrakar.metadatawiper.metadata.MetadataItem
import com.prateekmahendrakar.metadatawiper.metadata.MetadataWarning
import com.prateekmahendrakar.metadatawiper.metadata.ebml.EbmlElement
import com.prateekmahendrakar.metadatawiper.metadata.ebml.EbmlId
import com.prateekmahendrakar.metadatawiper.metadata.ebml.EbmlReader
import com.prateekmahendrakar.metadatawiper.metadata.io.BinaryReader
import com.prateekmahendrakar.metadatawiper.metadata.io.BlankedRange
import com.prateekmahendrakar.metadatawiper.metadata.io.FileSpan
import com.prateekmahendrakar.metadatawiper.metadata.nal.BitmapInfo
import com.prateekmahendrakar.metadatawiper.metadata.nal.DecoderConfiguration
import com.prateekmahendrakar.metadatawiper.metadata.nal.FrameFormat
import com.prateekmahendrakar.metadatawiper.metadata.nal.FrameStreamScanner
import com.prateekmahendrakar.metadatawiper.metadata.nal.VideoCodec

/*
 * Finds SEI user data in the video blocks of a Matroska file. Tracks have to be added before the
 * blocks are scanned. A track is only noted as unchecked when its codec isn't one this reads, or
 * its frames are compressed or laced.
 */
class MatroskaVideoScanner(private val reader: BinaryReader,
                           private val ebml: EbmlReader) {

    // region State

    private val frames = FrameStreamScanner(reader)
    private val formats = mutableMapOf<Long, FrameFormat>()

    val blanked: List<BlankedRange>
        get() = frames.blanked

    val warnings: List<MetadataWarning>
        get() = frames.warnings

    private val nalCodecs = mapOf("V_MPEG4/ISO/AVC" to VideoCodec.H264, "V_MPEGH/ISO/HEVC" to VideoCodec.Hevc)

    // Raw pixels, and codecs whose frames have no place for text or tags. ProRes names its encoder, in 4 letters.
    private val codecsWithoutUserData = setOf("V_VP8", "V_VP9", "V_AV1", "V_FFV1", "V_PRORES", "V_UNCOMPRESSED")

    private companion object {
        const val VIDEO_TRACK_TYPE = 0x01L
        const val VFW_CODEC = "V_MS/VFW/FOURCC"

        // A block's timestamp (2 bytes) and flags follow its track number.
        const val TIMESTAMP_SIZE = 2L
        const val BLOCK_FIELDS_SIZE = TIMESTAMP_SIZE + 1
        const val LACING_FLAGS = 0x06

        // Everything read from codec data is in its first few dozen bytes.
        const val MAX_CODEC_DATA_SIZE = 256L
    }

    // endregion State

    // region Methods

    fun items(): List<MetadataItem> = frames.items()

    fun addTracks(tracks: EbmlElement) {
        ebml.children(tracks).filter { it.id == EbmlId.TRACK_ENTRY }.forEach { addTrack(ebml.children(it)) }
    }

    fun scan(clusterChildren: List<EbmlElement>) {
        if (formats.isEmpty()) {
            return
        }
        for (child in clusterChildren) {
            when (child.id) {
                EbmlId.SIMPLE_BLOCK -> scanBlock(child)
                EbmlId.BLOCK_GROUP -> ebml.children(child).filter { it.id == EbmlId.BLOCK }.forEach { scanBlock(it) }
            }
        }
    }

    private fun addTrack(entry: List<EbmlElement>) {
        val number = unsigned(entry, EbmlId.TRACK_NUMBER) ?: return
        if (unsigned(entry, EbmlId.TRACK_TYPE) != VIDEO_TRACK_TYPE) {
            return
        }
        val codecId = entry.firstOrNull { it.id == EbmlId.CODEC_ID }?.let { ebml.readText(it) } ?: ""
        if (codecId in codecsWithoutUserData) {
            return
        }
        val codecData = codecData(entry)
        val bitmapInfo = if (codecId == VFW_CODEC) BitmapInfo(codecData) else null
        if (bitmapInfo?.holdsNoUserData == true) {
            return
        }
        scanConfiguration(entry, bitmapInfo, nalCodecs[codecId])
        val format = bitmapInfo?.frameFormat ?: nalCodecs[codecId]?.let { DecoderConfiguration.frameFormat(it, codecData) }
        if (format == null || entry.any { it.id == EbmlId.CONTENT_ENCODINGS }) {
            frames.noteUnchecked(bitmapInfo?.codecName ?: codecId)
        } else {
            formats[number] = format
        }
    }

    private fun scanConfiguration(entry: List<EbmlElement>,
                                  bitmapInfo: BitmapInfo?,
                                  codec: VideoCodec?) {
        val record = entry.firstOrNull { it.id == EbmlId.CODEC_PRIVATE }?.dataSpan ?: return
        val vfwCodec = bitmapInfo?.frameFormat?.codec
        when {
            vfwCodec != null -> frames.scanConfiguration(vfwCodec, FileSpan(record.start + BitmapInfo.HEADER_SIZE, record.end))
            codec != null -> frames.scanConfiguration(codec, record)
        }
    }

    private fun scanBlock(block: EbmlElement) {
        val format = formats[ebml.readVint(block.dataStart, block.end)] ?: return
        val frameStart = reader.position + BLOCK_FIELDS_SIZE
        if (frameStart > block.end) {
            throw MalformedFileException("Block at offset ${block.start} is too short")
        }
        reader.skip(TIMESTAMP_SIZE)
        if (reader.readU8() and LACING_FLAGS != 0) {
            frames.noteUnchecked(format.codec.displayName)
            return
        }
        frames.scan(format, FileSpan(frameStart, block.end))
    }

    private fun unsigned(entry: List<EbmlElement>,
                         id: Long): Long? = entry.firstOrNull { it.id == id }?.let { ebml.readUnsigned(it) }

    private fun codecData(entry: List<EbmlElement>): ByteArray {
        val element = entry.firstOrNull { it.id == EbmlId.CODEC_PRIVATE } ?: return ByteArray(0)
        reader.seek(element.dataStart)
        return reader.readBytes(minOf(element.dataLength, MAX_CODEC_DATA_SIZE).toInt())
    }

    // endregion Methods
}
