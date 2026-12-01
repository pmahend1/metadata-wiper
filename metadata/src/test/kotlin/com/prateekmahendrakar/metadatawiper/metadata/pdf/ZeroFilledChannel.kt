package com.prateekmahendrakar.metadatawiper.metadata.pdf

import java.nio.ByteBuffer
import java.nio.channels.NonWritableChannelException
import java.nio.channels.SeekableByteChannel

// [prefix], then [zeroCount] zero bytes that take no memory, then [suffix]: a large file for bounded-memory tests.
class ZeroFilledChannel(private val prefix: ByteArray,
                        private val zeroCount: Long,
                        private val suffix: ByteArray) : SeekableByteChannel {

    // region State

    private var position = 0L
    private val size = prefix.size + zeroCount + suffix.size

    // endregion State

    // region Methods

    override fun read(destination: ByteBuffer): Int {
        if (position >= size) {
            return -1
        }
        var count = 0
        while (destination.hasRemaining() && position < size) {
            val suffixStart = prefix.size + zeroCount
            when {
                position < prefix.size -> {
                    val length = minOf(destination.remaining().toLong(), prefix.size - position).toInt()
                    destination.put(prefix, position.toInt(), length)
                    position += length
                    count += length
                }
                position < suffixStart -> {
                    val length = minOf(destination.remaining().toLong(), suffixStart - position).toInt()
                    destination.put(ByteArray(length))
                    position += length
                    count += length
                }
                else -> {
                    val length = minOf(destination.remaining().toLong(), size - position).toInt()
                    destination.put(suffix, (position - suffixStart).toInt(), length)
                    position += length
                    count += length
                }
            }
        }
        return count
    }

    override fun write(source: ByteBuffer): Int = throw NonWritableChannelException()

    override fun position(): Long = position

    override fun position(newPosition: Long): SeekableByteChannel {
        position = newPosition
        return this
    }

    override fun size(): Long = size

    override fun truncate(size: Long): SeekableByteChannel = throw NonWritableChannelException()

    override fun isOpen(): Boolean = true

    override fun close() = Unit

    // endregion Methods
}
