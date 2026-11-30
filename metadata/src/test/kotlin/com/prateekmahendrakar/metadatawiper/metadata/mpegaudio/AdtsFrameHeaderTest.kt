package com.prateekmahendrakar.metadatawiper.metadata.mpegaudio

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class AdtsFrameHeaderTest {

    @Test
    fun readsTheHeaderFields() {
        val header = AdtsFrameHeader.parse(AudioFrames.adts(frameLength = 371))!!

        assertEquals(371, header.frameLength)
        assertEquals(1, header.profile)
        assertEquals(4, header.sampleRateIndex)
        assertEquals(2, header.channelConfiguration)
        assertFalse(header.hasCrc)
        assertEquals(AdtsFrameHeader.SIZE, header.headerLength)
    }

    @Test
    fun rejectsInvalidHeaders() {
        val valid = AudioFrames.adts()
        val cases = mapOf("MPEG audio layer bits" to valid.copyOf().also { it[1] = 0xFB.toByte() },
                          "reserved sample rate" to valid.copyOf().also { it[2] = (0x50 and 0xC3 or (13 shl 2)).toByte() },
                          "frame shorter than its header" to AudioFrames.adts(frameLength = 7).copyOf(7),
                          "too short" to valid.copyOf(6))

        for ((name, bytes) in cases) {
            assertNull(name, AdtsFrameHeader.parse(bytes))
        }
    }

    @Test
    fun matchesFramesOfTheSameStream() {
        val first = AdtsFrameHeader.parse(AudioFrames.adts(64))!!
        val longer = AdtsFrameHeader.parse(AudioFrames.adts(200))!!
        val mono = AdtsFrameHeader.parse(AudioFrames.adts(64).also { it[3] = (it[3].toInt() and 0x3F or 0x40).toByte() })!!

        assertTrue(first.belongsToSameStream(longer))
        assertFalse(first.belongsToSameStream(mono))
    }
}
