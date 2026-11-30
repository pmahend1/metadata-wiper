package com.prateekmahendrakar.metadatawiper.metadata.mpegaudio

/*
 * The 7-byte header (9 with a CRC) in front of every frame of a raw AAC stream. Like MPEG
 * audio it has no magic number, so a header only counts once the one at [frameLength] after
 * it matches too. [frameLength] includes the header.
 */
data class AdtsFrameHeader(val isMpeg2: Boolean,
                           val profile: Int,
                           val sampleRateIndex: Int,
                           val channelConfiguration: Int,
                           val hasCrc: Boolean,
                           val frameLength: Int) {

    // region State

    val headerLength: Int
        get() = if (hasCrc) SIZE_WITH_CRC else SIZE

    companion object {
        const val SIZE = 7
        const val SIZE_WITH_CRC = 9

        // Indexes 13 and 14 are reserved, and 15 (an explicit rate) isn't allowed in ADTS.
        private const val MAX_SAMPLE_RATE_INDEX = 12

        // Null when the bytes at [offset] aren't a valid header.
        fun parse(bytes: ByteArray,
                  offset: Int = 0): AdtsFrameHeader? {
            if (offset < 0 || bytes.size - offset < SIZE) {
                return null
            }
            fun byteAt(index: Int): Int = bytes[offset + index].toInt() and 0xFF

            // A 12-bit sync word, then layer bits that are always 00.
            if (byteAt(0) != 0xFF || byteAt(1) and 0xF6 != 0xF0) {
                return null
            }
            val sampleRateIndex = byteAt(2) ushr 2 and 0xF
            if (sampleRateIndex > MAX_SAMPLE_RATE_INDEX) {
                return null
            }
            val hasCrc = byteAt(1) and 0x1 == 0
            val frameLength = (byteAt(3) and 0x3 shl 11) or (byteAt(4) shl 3) or (byteAt(5) ushr 5)
            val header = AdtsFrameHeader(isMpeg2 = byteAt(1) and 0x8 != 0,
                                         profile = byteAt(2) ushr 6,
                                         sampleRateIndex = sampleRateIndex,
                                         channelConfiguration = (byteAt(2) and 0x1 shl 2) or (byteAt(3) ushr 6),
                                         hasCrc = hasCrc,
                                         frameLength = frameLength)
            return if (frameLength > header.headerLength) header else null
        }
    }

    // endregion State

    // region Methods

    fun belongsToSameStream(other: AdtsFrameHeader): Boolean {
        return isMpeg2 == other.isMpeg2 &&
               profile == other.profile &&
               sampleRateIndex == other.sampleRateIndex &&
               channelConfiguration == other.channelConfiguration
    }

    // endregion Methods
}
