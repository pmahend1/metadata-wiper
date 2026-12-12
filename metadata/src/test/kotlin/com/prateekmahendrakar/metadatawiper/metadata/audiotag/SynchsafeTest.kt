package com.prateekmahendrakar.metadatawiper.metadata.audiotag

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class SynchsafeTest {

    // region Methods

    @Test
    fun decodesSevenBitsPerByte() {
        assertEquals(0x0FFFFFFFL, Synchsafe.decode(byteArrayOf(0x7F, 0x7F, 0x7F, 0x7F)))
        assertEquals(0x81L, Synchsafe.decode(byteArrayOf(9, 1, 1), offset = 1, count = 2))
    }

    @Test
    fun refusesRangesOutsideTheBytesAndBytesWithTheTopBitSet() {
        val bytes = byteArrayOf(1, 2, 3, 4)
        assertNull(Synchsafe.decode(bytes, offset = 2))
        assertNull(Synchsafe.decode(bytes, offset = -1))
        assertNull(Synchsafe.decode(bytes, count = -1))
        assertNull(Synchsafe.decode(byteArrayOf(0, 0, 0, 0x80.toByte())))
    }

    // endregion Methods
}
