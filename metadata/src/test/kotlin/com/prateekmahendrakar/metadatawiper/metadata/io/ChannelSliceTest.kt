package com.prateekmahendrakar.metadatawiper.metadata.io

import com.prateekmahendrakar.metadatawiper.metadata.MalformedFileException
import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertThrows
import org.junit.Assert.assertTrue
import org.junit.Test
import java.nio.ByteBuffer
import java.nio.channels.ClosedChannelException
import java.nio.channels.NonWritableChannelException

class ChannelSliceTest {

    private val bytes = ByteArray(100) { it.toByte() }

    @Test
    fun readsOnlyItsSpanWithRelativePositions() {
        val slice = ChannelSlice(ByteArrayChannel(bytes), FileSpan(10, 30))
        val reader = BinaryReader(slice)

        assertEquals(20L, reader.size)
        assertArrayEquals(bytes.copyOfRange(10, 30), reader.readBytes(20))
        reader.seek(5)
        assertEquals(15, reader.readU8())
        reader.seek(18)
        assertThrows(MalformedFileException::class.java) { reader.readBytes(3) }
    }

    @Test
    fun stopsAtTheEndOfTheSpanEvenWithALargerBuffer() {
        val slice = ChannelSlice(ByteArrayChannel(bytes), FileSpan(90, 95))
        val buffer = ByteBuffer.allocate(50)

        assertEquals(5, slice.read(buffer))
        assertEquals(-1, slice.read(buffer))
        assertArrayEquals(bytes.copyOfRange(90, 95), buffer.array().copyOf(buffer.position()))
    }

    @Test
    fun readsNothingIntoAFullBuffer() {
        val slice = ChannelSlice(ByteArrayChannel(bytes), FileSpan(90, 95))

        assertEquals(0, slice.read(ByteBuffer.allocate(0)))
        assertEquals(0L, slice.position())
    }

    @Test
    fun readsFromAnyPositionTheParentIsLeftAt() {
        val parent = ByteArrayChannel(bytes)
        val slice = ChannelSlice(parent, FileSpan(40, 50))
        parent.position(3)
        val buffer = ByteBuffer.allocate(2)
        slice.read(buffer)

        assertArrayEquals(byteArrayOf(40, 41), buffer.array())
    }

    @Test
    fun isReadOnlyAndLeavesTheParentOpen() {
        val parent = ByteArrayChannel(bytes)
        val slice = ChannelSlice(parent, FileSpan(0, 10))

        assertThrows(NonWritableChannelException::class.java) { slice.write(ByteBuffer.allocate(1)) }
        assertThrows(NonWritableChannelException::class.java) { slice.truncate(1) }
        slice.close()
        assertFalse(slice.isOpen)
        assertTrue(parent.isOpen)
        assertThrows(ClosedChannelException::class.java) { slice.read(ByteBuffer.allocate(1)) }
    }

    @Test
    fun rejectsSpansOutsideTheParent() {
        assertThrows(IllegalArgumentException::class.java) { ChannelSlice(ByteArrayChannel(bytes), FileSpan(90, 101)) }
        assertThrows(IllegalArgumentException::class.java) { ChannelSlice(ByteArrayChannel(bytes), FileSpan(-1, 5)) }
    }
}
