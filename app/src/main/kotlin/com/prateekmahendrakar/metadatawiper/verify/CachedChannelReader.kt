package com.prateekmahendrakar.metadatawiper.verify

import java.nio.ByteBuffer
import java.nio.channels.SeekableByteChannel

/*
 * Positional reads served from a few large, aligned blocks. A cloud provider's descriptor turns
 * every channel read into a round trip to the provider's process, and media extractors make
 * thousands of small reads, so caching turns those into a handful of large ones. Not thread-safe;
 * the size is read once because the file can't change while it's being verified.
 */
class CachedChannelReader(private val channel: SeekableByteChannel,
                          private val blockSize: Int = DEFAULT_BLOCK_SIZE,
                          private val maxBlocks: Int = DEFAULT_MAX_BLOCKS) {

    // region State

    companion object {
        const val DEFAULT_BLOCK_SIZE = 512 * 1024
        const val DEFAULT_MAX_BLOCKS = 8
    }

    val size: Long = channel.size()

    // Access-ordered, so the first entry is always the least recently used.
    private val blocks = LinkedHashMap<Long, CachedBlock>(maxBlocks, 0.75f, true)

    // endregion State

    // region Methods

    // Returns the bytes copied, or -1 at the end of the channel.
    fun read(position: Long,
             buffer: ByteArray,
             offset: Int,
             length: Int): Int {
        if (position >= size) {
            return -1
        }
        var copied = 0
        while (copied < length && position + copied < size) {
            val current = position + copied
            val index = current / blockSize
            val block = blockAt(index)
            val start = (current - index * blockSize).toInt()
            if (start >= block.length) {
                break
            }
            val count = minOf(length - copied, block.length - start)
            System.arraycopy(block.bytes, start, buffer, offset + copied, count)
            copied += count
        }
        return if (copied == 0 && length > 0) -1 else copied
    }

    private fun blockAt(index: Long): CachedBlock {
        val cached = blocks[index]
        if (cached != null) {
            return cached
        }
        val bytes = if (blocks.size >= maxBlocks) evictLeastRecentlyUsed() else ByteArray(blockSize)
        val block = CachedBlock(bytes, fill(index * blockSize, bytes))
        blocks[index] = block
        return block
    }

    private fun evictLeastRecentlyUsed(): ByteArray {
        val eldest = blocks.entries.first()
        blocks.remove(eldest.key)
        return eldest.value.bytes
    }

    private fun fill(start: Long,
                     bytes: ByteArray): Int {
        val target = ByteBuffer.wrap(bytes, 0, minOf(bytes.size.toLong(), size - start).toInt())
        channel.position(start)
        while (target.hasRemaining()) {
            if (channel.read(target) <= 0) {
                break
            }
        }
        return target.position()
    }

    // endregion Methods
}
