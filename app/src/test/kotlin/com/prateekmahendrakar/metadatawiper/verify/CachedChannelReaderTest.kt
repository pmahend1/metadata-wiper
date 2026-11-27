package com.prateekmahendrakar.metadatawiper.verify

import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Test
import kotlin.random.Random

class CachedChannelReaderTest {

    // region State

    private companion object {
        const val BLOCK_SIZE = 16
    }

    private val source = ByteArray(100) { it.toByte() }

    // endregion State

    // region Methods

    @Test
    fun randomReadsMatchTheSource() {
        val reader = CachedChannelReader(CountingChannel(source), blockSize = BLOCK_SIZE, maxBlocks = 2)
        val random = Random(42)
        repeat(500) {
            val position = random.nextInt(source.size).toLong()
            val length = random.nextInt(1, 40)
            val buffer = ByteArray(length + 4)
            val read = reader.read(position, buffer, 4, length)

            val expected = minOf(length, source.size - position.toInt())
            assertEquals(expected, read)
            assertArrayEquals(source.copyOfRange(position.toInt(), position.toInt() + expected), buffer.copyOfRange(4, 4 + read))
        }
    }

    @Test
    fun readsAcrossBlockBoundaries() {
        val reader = CachedChannelReader(CountingChannel(source), blockSize = BLOCK_SIZE)
        val buffer = ByteArray(40)
        assertEquals(40, reader.read(10, buffer, 0, 40))
        assertArrayEquals(source.copyOfRange(10, 50), buffer)
    }

    @Test
    fun readsTheShortLastBlock() {
        val reader = CachedChannelReader(CountingChannel(source), blockSize = BLOCK_SIZE)
        val buffer = ByteArray(10)
        assertEquals(4, reader.read(96, buffer, 0, 10))
        assertArrayEquals(source.copyOfRange(96, 100), buffer.copyOf(4))
    }

    @Test
    fun returnsMinusOneAtTheEnd() {
        val reader = CachedChannelReader(CountingChannel(source), blockSize = BLOCK_SIZE)
        assertEquals(-1, reader.read(100, ByteArray(8), 0, 8))
        assertEquals(-1, reader.read(500, ByteArray(8), 0, 8))
    }

    @Test
    fun returnsZeroForAnEmptyRequest() {
        val reader = CachedChannelReader(CountingChannel(source), blockSize = BLOCK_SIZE)
        assertEquals(0, reader.read(10, ByteArray(8), 0, 0))
    }

    @Test
    fun smallReadsInOneBlockTouchTheChannelOnce() {
        val channel = CountingChannel(source)
        val reader = CachedChannelReader(channel, blockSize = BLOCK_SIZE)
        for (position in 0L until BLOCK_SIZE) {
            reader.read(position, ByteArray(1), 0, 1)
        }
        assertEquals(1, channel.reads)
    }

    @Test
    fun readsTheSizeOnce() {
        val channel = CountingChannel(source)
        val reader = CachedChannelReader(channel, blockSize = BLOCK_SIZE)
        repeat(10) {
            reader.read(it.toLong(), ByteArray(1), 0, 1)
            reader.size
        }
        assertEquals(1, channel.sizeCalls)
    }

    @Test
    fun evictsTheLeastRecentlyUsedBlock() {
        val channel = CountingChannel(source)
        val reader = CachedChannelReader(channel, blockSize = BLOCK_SIZE, maxBlocks = 2)
        val buffer = ByteArray(1)
        reader.read(0, buffer, 0, 1)
        reader.read(BLOCK_SIZE.toLong(), buffer, 0, 1)
        reader.read(0, buffer, 0, 1)
        reader.read(2L * BLOCK_SIZE, buffer, 0, 1)
        assertEquals(3, channel.reads)

        // Block 0 was used more recently than block 1, so block 1 went.
        reader.read(0, buffer, 0, 1)
        assertEquals(3, channel.reads)
        reader.read(BLOCK_SIZE.toLong(), buffer, 0, 1)
        assertEquals(4, channel.reads)
        assertEquals(source[BLOCK_SIZE], buffer[0])
    }

    // endregion Methods
}
