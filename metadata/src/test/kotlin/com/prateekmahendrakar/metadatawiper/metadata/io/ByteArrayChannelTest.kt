package com.prateekmahendrakar.metadatawiper.metadata.io

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertThrows
import org.junit.Assert.assertTrue
import org.junit.Test
import java.nio.ByteBuffer
import java.nio.channels.NonWritableChannelException

class ByteArrayChannelTest {

    // region Methods

    @Test
    fun readsToTheEndAndThenReportsIt() {
        val channel = ByteArrayChannel(byteArrayOf(1, 2, 3))
        val buffer = ByteBuffer.allocate(8)
        assertEquals(3, channel.read(buffer))
        assertEquals(-1, channel.read(buffer))
        assertEquals(3L, channel.position())
    }

    @Test
    fun isReadOnlyAndClosable() {
        val channel = ByteArrayChannel(ByteArray(4))
        assertThrows(NonWritableChannelException::class.java) { channel.write(ByteBuffer.allocate(1)) }
        assertThrows(NonWritableChannelException::class.java) { channel.truncate(0) }
        assertThrows(IllegalArgumentException::class.java) { channel.position(-1) }
        assertTrue(channel.isOpen)
        channel.close()
        assertFalse(channel.isOpen)
    }

    // endregion Methods
}
