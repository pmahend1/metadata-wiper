package com.prateekmahendrakar.metadatawiper.metadata.nal

/*
 * Reads how frames are split into NAL units from the codec data stored beside a track: an
 * `avcC`/`hvcC` record gives the length size, and parameter sets behind start codes mean the
 * frames use start codes too.
 */
object DecoderConfiguration {

    // region State

    private const val START_CODE_END: Byte = 0x01
    private val startCodeLengths = 3..4

    // endregion State

    // region Methods

    // [bytes] may be just the start of the record. Null when it's neither form, so the frames can't be split.
    fun frameFormat(codec: VideoCodec,
                    bytes: ByteArray): FrameFormat? {
        if (startsWithStartCode(bytes)) {
            return FrameFormat(codec, lengthSize = null)
        }
        if (bytes.size <= codec.lengthSizeOffset) {
            return null
        }
        val lengthSize = (bytes[codec.lengthSizeOffset].toInt() and 0x03) + 1
        return if (lengthSize in LengthPrefixedNalScanner.lengthSizes) FrameFormat(codec, lengthSize) else null
    }

    // 00 00 01 or 00 00 00 01.
    fun startsWithStartCode(bytes: ByteArray): Boolean {
        val firstNonZero = bytes.indexOfFirst { it != 0.toByte() }
        return firstNonZero + 1 in startCodeLengths && bytes[firstNonZero] == START_CODE_END
    }

    // endregion Methods
}
