package com.prateekmahendrakar.metadatawiper.metadata.nal

import java.util.Locale

/*
 * The video format AVI stores in `strf` and Matroska in a `V_MS/VFW/FOURCC` track's private data:
 * a BITMAPINFOHEADER, whose compression field names the codec, then the codec's own data.
 * [bytes] may be just the start of it.
 */
class BitmapInfo(bytes: ByteArray) {

    // region State

    private val codecData = if (bytes.size > HEADER_SIZE) bytes.copyOfRange(HEADER_SIZE, bytes.size) else ByteArray(0)

    // Zero when the header is cut short, which also means uncompressed, so [isUncompressed] checks the size too.
    private val compression = if (bytes.size < COMPRESSION_END) 0L else littleEndian(bytes)

    private val isUncompressed = bytes.size >= COMPRESSION_END && compression <= BI_BITFIELDS

    val codecName: String = fourCc()

    val holdsNoUserData: Boolean = isUncompressed || codecName.uppercase(Locale.ROOT) in codecsWithoutUserData

    // Null when the codec isn't H.264 or HEVC, or its data doesn't say how frames are split.
    val frameFormat: FrameFormat? = nalCodecs[codecName.uppercase(Locale.ROOT)]?.let { codec ->
        if (codecData.isEmpty()) FrameFormat(codec, lengthSize = null) else DecoderConfiguration.frameFormat(codec, codecData)
    }

    companion object {
        const val HEADER_SIZE = 40

        private const val COMPRESSION_OFFSET = 16
        private const val COMPRESSION_END = 20

        // BI_RGB, BI_RLE8, BI_RLE4 and BI_BITFIELDS are numbers; any other compression is a FourCC.
        private const val BI_BITFIELDS = 3L

        private val printable = ' '..'~'

        private val nalCodecs = mapOf("H264" to VideoCodec.H264, "X264" to VideoCodec.H264, "AVC1" to VideoCodec.H264,
                                      "DAVC" to VideoCodec.H264, "HEVC" to VideoCodec.Hevc, "H265" to VideoCodec.Hevc,
                                      "X265" to VideoCodec.Hevc, "HEV1" to VideoCodec.Hevc, "HVC1" to VideoCodec.Hevc)

        // Raw pixels, and codecs whose frames have no place for text or tags. ProRes names its encoder, in 4 letters.
        private val codecsWithoutUserData = setOf("DIB ", "RGB ", "YUY2", "YUYV", "UYVY", "I420", "IYUV", "YV12", "NV12",
                                                  "FFV1", "VP80", "VP90", "AV01", "APCO", "APCS", "APCN", "APCH", "AP4H", "AP4X")
    }

    // endregion State

    // region Methods

    private fun littleEndian(bytes: ByteArray): Long {
        return (COMPRESSION_OFFSET until COMPRESSION_END).reversed().fold(0L) { value, index -> (value shl 8) or (bytes[index].toLong() and 0xFF) }
    }

    private fun fourCc(): String {
        val text = String(CharArray(4) { ((compression shr (8 * it)) and 0xFF).toInt().toChar() })
        return if (text.all { it in printable }) text else String.format(Locale.ROOT, "0x%X", compression)
    }

    // endregion Methods
}
