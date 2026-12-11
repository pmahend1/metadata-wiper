package com.prateekmahendrakar.metadatawiper.verify

import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner

@RunWith(RobolectricTestRunner::class)
class ChannelMediaDataSourceTest {

    // region Methods

    @Test
    fun theFrameworkReadsThroughTheChannel() {
        val bytes = ByteArray(100) { it.toByte() }
        val source = ChannelMediaDataSource(CountingChannel(bytes))
        val buffer = ByteArray(10)

        assertEquals(100L, source.size)
        assertEquals(10, source.readAt(40, buffer, 0, 10))
        assertArrayEquals(bytes.copyOfRange(40, 50), buffer)

        source.close()
    }

    @Test
    fun onlyVideoTracksAreVideo() {
        assertTrue(track("video/avc").isVideo)
        assertFalse(track("audio/mp4a-latm").isVideo)
    }

    private fun track(mimeType: String): MediaTrack {
        return MediaTrack(index = 0,
                          mimeType = mimeType,
                          width = null,
                          height = null,
                          sampleRate = null,
                          channelCount = null,
                          durationUs = null,
                          maxSampleSize = null)
    }

    // endregion Methods
}
