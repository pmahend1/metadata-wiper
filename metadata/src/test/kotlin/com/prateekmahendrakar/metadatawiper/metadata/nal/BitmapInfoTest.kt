package com.prateekmahendrakar.metadatawiper.metadata.nal

import com.prateekmahendrakar.metadatawiper.metadata.nal.SeiTestData.bitmapInfo
import com.prateekmahendrakar.metadatawiper.metadata.nal.SeiTestData.decoderConfiguration
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class BitmapInfoTest {

    // region Methods

    @Test
    fun readsHowFramesAreSplit() {
        assertEquals(FrameFormat(VideoCodec.H264, null), BitmapInfo(bitmapInfo("h264")).frameFormat)
        assertEquals(FrameFormat(VideoCodec.H264, null), BitmapInfo(bitmapInfo("H264", byteArrayOf(0, 0, 0, 1, 0x67))).frameFormat)
        assertEquals(FrameFormat(VideoCodec.Hevc, null), BitmapInfo(bitmapInfo("HEVC", byteArrayOf(0, 0, 1, 0x40))).frameFormat)
        assertEquals(FrameFormat(VideoCodec.H264, 4), BitmapInfo(bitmapInfo("avc1", decoderConfiguration(VideoCodec.H264, 4))).frameFormat)
        assertEquals(FrameFormat(VideoCodec.Hevc, 2), BitmapInfo(bitmapInfo("hvc1", decoderConfiguration(VideoCodec.Hevc, 2))).frameFormat)
    }

    @Test
    fun givesNoFormatWhenTheConfigurationIsUnusable() {
        val unusable = listOf(byteArrayOf(1, 0x64), ByteArray(3), decoderConfiguration(VideoCodec.H264, 3))
        for (config in unusable) {
            val info = BitmapInfo(bitmapInfo("H264", config))
            assertNull(info.frameFormat)
            assertFalse(info.holdsNoUserData)
        }
    }

    @Test
    fun knowsWhichCodecsHoldNoUserData() {
        assertTrue(BitmapInfo(ByteArray(40)).holdsNoUserData)
        assertTrue(BitmapInfo(bitmapInfo("yuy2")).holdsNoUserData)
        assertTrue(BitmapInfo(bitmapInfo("apch")).holdsNoUserData)
        assertFalse(BitmapInfo(bitmapInfo("XVID")).holdsNoUserData)
        assertFalse("Cut short, so the codec isn't known", BitmapInfo(ByteArray(19)).holdsNoUserData)
    }

    @Test
    fun namesTheCodec() {
        assertEquals("XVID", BitmapInfo(bitmapInfo("XVID")).codecName)
        assertEquals("0x1000001", BitmapInfo(bitmapInfo("\u0001\u0000\u0000\u0001")).codecName)
    }

    // endregion Methods
}
