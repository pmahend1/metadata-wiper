package com.prateekmahendrakar.metadatawiper.metadata.mpegaudio

/*
 * The 4-byte header in front of every MPEG-1/2/2.5 audio frame (MP1, MP2, MP3). There's no
 * magic number, so a header only counts once the one at [frameLength] after it matches too.
 * Free-format streams (bitrate index 0) are rejected: their frame length can't be computed.
 */
data class MpegAudioFrameHeader(val version: MpegAudioVersion,
                                val layer: MpegAudioLayer,
                                val bitrate: Int,
                                val sampleRate: Int,
                                val hasPadding: Boolean,
                                val channelMode: Int,
                                val frameLength: Int) {

    // region State

    companion object {
        const val SIZE = 4

        private const val SYNC_MASK = 0xFFE00000.toInt()
        private const val BITRATE_INDEX_FREE = 0
        private const val BITRATE_INDEX_BAD = 15
        private const val SAMPLE_RATE_INDEX_RESERVED = 3
        private const val EMPHASIS_RESERVED = 2
        private const val LAYER1_SLOT_SIZE = 4

        // Kilobits per second by bitrate index 1–14.
        private val mpeg1Layer1Bitrates = intArrayOf(32, 64, 96, 128, 160, 192, 224, 256, 288, 320, 352, 384, 416, 448)
        private val mpeg1Layer2Bitrates = intArrayOf(32, 48, 56, 64, 80, 96, 112, 128, 160, 192, 224, 256, 320, 384)
        private val mpeg1Layer3Bitrates = intArrayOf(32, 40, 48, 56, 64, 80, 96, 112, 128, 160, 192, 224, 256, 320)
        private val mpeg2Layer1Bitrates = intArrayOf(32, 48, 56, 64, 80, 96, 112, 128, 144, 160, 176, 192, 224, 256)
        private val mpeg2Layer23Bitrates = intArrayOf(8, 16, 24, 32, 40, 48, 56, 64, 80, 96, 112, 128, 144, 160)

        private val mpeg1SampleRates = intArrayOf(44_100, 48_000, 32_000)
        private val mpeg2SampleRates = intArrayOf(22_050, 24_000, 16_000)
        private val mpeg25SampleRates = intArrayOf(11_025, 12_000, 8_000)

        // Null when the bytes at [offset] aren't a valid header.
        fun parse(bytes: ByteArray,
                  offset: Int = 0): MpegAudioFrameHeader? {
            if (offset < 0 || bytes.size - offset < SIZE) {
                return null
            }
            val word = (bytes[offset].toInt() and 0xFF shl 24) or
                       (bytes[offset + 1].toInt() and 0xFF shl 16) or
                       (bytes[offset + 2].toInt() and 0xFF shl 8) or
                       (bytes[offset + 3].toInt() and 0xFF)
            if (word and SYNC_MASK != SYNC_MASK) {
                return null
            }
            val version = when (word ushr 19 and 0x3) {
                0 -> MpegAudioVersion.Mpeg25
                2 -> MpegAudioVersion.Mpeg2
                3 -> MpegAudioVersion.Mpeg1
                else -> return null
            }
            // Layer bits 00 are reserved here; ADTS uses them.
            val layer = when (word ushr 17 and 0x3) {
                1 -> MpegAudioLayer.Layer3
                2 -> MpegAudioLayer.Layer2
                3 -> MpegAudioLayer.Layer1
                else -> return null
            }
            val bitrateIndex = word ushr 12 and 0xF
            val sampleRateIndex = word ushr 10 and 0x3
            if (bitrateIndex == BITRATE_INDEX_FREE || bitrateIndex == BITRATE_INDEX_BAD) {
                return null
            }
            if (sampleRateIndex == SAMPLE_RATE_INDEX_RESERVED || word and 0x3 == EMPHASIS_RESERVED) {
                return null
            }

            val bitrate = bitrates(version, layer)[bitrateIndex - 1] * 1000
            val sampleRate = sampleRates(version)[sampleRateIndex]
            val hasPadding = word ushr 9 and 0x1 == 1
            val padding = if (hasPadding) 1 else 0
            val frameLength = when (layer) {
                MpegAudioLayer.Layer1 -> (12 * bitrate / sampleRate + padding) * LAYER1_SLOT_SIZE
                MpegAudioLayer.Layer2 -> 144 * bitrate / sampleRate + padding
                MpegAudioLayer.Layer3 -> if (version == MpegAudioVersion.Mpeg1) 144 * bitrate / sampleRate + padding else 72 * bitrate / sampleRate + padding
            }
            return MpegAudioFrameHeader(version, layer, bitrate, sampleRate, hasPadding, word ushr 6 and 0x3, frameLength)
        }

        private fun bitrates(version: MpegAudioVersion,
                             layer: MpegAudioLayer): IntArray {
            if (version == MpegAudioVersion.Mpeg1) {
                return when (layer) {
                    MpegAudioLayer.Layer1 -> mpeg1Layer1Bitrates
                    MpegAudioLayer.Layer2 -> mpeg1Layer2Bitrates
                    MpegAudioLayer.Layer3 -> mpeg1Layer3Bitrates
                }
            }
            return if (layer == MpegAudioLayer.Layer1) mpeg2Layer1Bitrates else mpeg2Layer23Bitrates
        }

        private fun sampleRates(version: MpegAudioVersion): IntArray {
            return when (version) {
                MpegAudioVersion.Mpeg1 -> mpeg1SampleRates
                MpegAudioVersion.Mpeg2 -> mpeg2SampleRates
                MpegAudioVersion.Mpeg25 -> mpeg25SampleRates
            }
        }
    }

    // endregion State

    // region Methods

    // Bitrate, padding and (in joint stereo) the channel mode may change from frame to frame; the stream's shape may not.
    fun belongsToSameStream(other: MpegAudioFrameHeader): Boolean {
        return version == other.version && layer == other.layer && sampleRate == other.sampleRate
    }

    // endregion Methods
}
