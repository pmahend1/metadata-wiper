package com.prateekmahendrakar.metadatawiper.verify

import org.junit.Assert.assertEquals
import org.junit.Test

class RemovedAudioDurationTest {

    // region Methods

    @Test
    fun allowsOneAmrFramePerRemovedByte() {
        assertEquals(400_000L, RemovedAudioDuration.allowanceUs("audio/amr-wb", bitrate = null, removedBytes = 20))
        assertEquals(400_000L, RemovedAudioDuration.allowanceUs("audio/3gpp", bitrate = 12_200, removedBytes = 20))
    }

    @Test
    fun estimatesOtherAudioFromTheBitrate() {
        assertEquals(1_000_000L, RemovedAudioDuration.allowanceUs("audio/mpeg", bitrate = 128_000, removedBytes = 16_000))
    }

    @Test
    fun allowsNothingWithoutABitrateOrRemovedBytes() {
        assertEquals(0L, RemovedAudioDuration.allowanceUs("audio/mpeg", bitrate = null, removedBytes = 16_000))
        assertEquals(0L, RemovedAudioDuration.allowanceUs("audio/mpeg", bitrate = 0, removedBytes = 16_000))
        assertEquals(0L, RemovedAudioDuration.allowanceUs("audio/amr-wb", bitrate = null, removedBytes = 0))
        assertEquals(0L, RemovedAudioDuration.allowanceUs("audio/amr-wb", bitrate = null, removedBytes = -5))
    }

    // endregion Methods
}
