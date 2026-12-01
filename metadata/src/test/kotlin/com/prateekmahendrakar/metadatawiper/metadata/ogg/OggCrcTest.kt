package com.prateekmahendrakar.metadatawiper.metadata.ogg

import org.junit.Assert.assertEquals
import org.junit.Test

class OggCrcTest {

    // region Methods

    // The standard check input; 0x765E7680 for CRC-32/CKSUM, whose final XOR Ogg leaves out.
    @Test
    fun matchesTheReferenceCheckValue() {
        assertEquals(0x89A1897F.toInt(), OggCrc.of("123456789".toByteArray()))
    }

    @Test
    fun isZeroForNoBytes() {
        assertEquals(0, OggCrc.of(ByteArray(0)))
    }

    // endregion Methods
}
