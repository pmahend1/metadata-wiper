package com.prateekmahendrakar.metadatawiper.metadata.mpegaudio

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class MpegAudioFrameHeaderTest {

    @Test
    fun computesFrameLengthsForEachVersionAndLayer() {
        // Header word → (version, layer, bitrate, sample rate, frame length).
        val cases = mapOf(0xFFFB9064.toInt() to Expected(MpegAudioVersion.Mpeg1, MpegAudioLayer.Layer3, 128_000, 44_100, 417),
                          0xFFFB9264.toInt() to Expected(MpegAudioVersion.Mpeg1, MpegAudioLayer.Layer3, 128_000, 44_100, 418),
                          0xFFFBE444.toInt() to Expected(MpegAudioVersion.Mpeg1, MpegAudioLayer.Layer3, 320_000, 48_000, 960),
                          0xFFFDA444.toInt() to Expected(MpegAudioVersion.Mpeg1, MpegAudioLayer.Layer2, 192_000, 48_000, 576),
                          0xFFFFE844.toInt() to Expected(MpegAudioVersion.Mpeg1, MpegAudioLayer.Layer1, 448_000, 32_000, 672),
                          0xFFF38044.toInt() to Expected(MpegAudioVersion.Mpeg2, MpegAudioLayer.Layer3, 64_000, 22_050, 208),
                          0xFFE31844.toInt() to Expected(MpegAudioVersion.Mpeg25, MpegAudioLayer.Layer3, 8_000, 8_000, 72),
                          0xFFF5E844.toInt() to Expected(MpegAudioVersion.Mpeg2, MpegAudioLayer.Layer2, 160_000, 16_000, 1440))

        for ((word, expected) in cases) {
            val header = MpegAudioFrameHeader.parse(bytes(word))!!
            assertEquals(Integer.toHexString(word), expected, Expected(header.version, header.layer, header.bitrate, header.sampleRate, header.frameLength))
        }
    }

    @Test
    fun rejectsInvalidHeaders() {
        val cases = mapOf("no sync" to 0xFFDB9064.toInt(),
                          "reserved version" to 0xFFEB9064.toInt(),
                          "layer 00 (ADTS)" to 0xFFF99064.toInt(),
                          "free format" to 0xFFFB0064.toInt(),
                          "bad bitrate" to 0xFFFBF064.toInt(),
                          "reserved sample rate" to 0xFFFB9C64.toInt(),
                          "reserved emphasis" to 0xFFFB9066.toInt(),
                          "JPEG start of image" to 0xFFD8FFE0.toInt())

        for ((name, word) in cases) {
            assertNull(name, MpegAudioFrameHeader.parse(bytes(word)))
        }
        assertNull(MpegAudioFrameHeader.parse(byteArrayOf(0xFF.toByte(), 0xFB.toByte(), 0x90.toByte())))
    }

    @Test
    fun matchesFramesOfTheSameStream() {
        val first = MpegAudioFrameHeader.parse(bytes(0xFFFB9064.toInt()))!!
        val padded = MpegAudioFrameHeader.parse(bytes(0xFFFBE264.toInt()))!!
        val otherRate = MpegAudioFrameHeader.parse(bytes(0xFFFB9464.toInt()))!!

        assertTrue(first.belongsToSameStream(padded))
        assertFalse(first.belongsToSameStream(otherRate))
    }

    private fun bytes(word: Int): ByteArray = ByteArray(4) { (word shr (8 * (3 - it))).toByte() }

    private data class Expected(val version: MpegAudioVersion,
                                val layer: MpegAudioLayer,
                                val bitrate: Int,
                                val sampleRate: Int,
                                val frameLength: Int)
}
