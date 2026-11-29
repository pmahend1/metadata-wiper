package com.prateekmahendrakar.metadatawiper.verify

import java.nio.ByteBuffer
import java.nio.channels.NonWritableChannelException
import java.nio.channels.SeekableByteChannel

// An in-memory channel that counts round trips, standing in for a cloud provider's descriptor.
class CountingChannel(private val bytes: ByteArray) : SeekableByteChannel {

    // region State

    var reads = 0
        private set

    var sizeCalls = 0
        private set

    private var position = 0L

    // endregion State

    // region Methods

    override fun read(destination: ByteBuffer): Int {
        reads++
        if (position >= bytes.size) {
            return -1
        }
        val count = minOf(destination.remaining().toLong(), bytes.size - position).toInt()
        destination.put(bytes, position.toInt(), count)
        position += count
        return count
    }

    override fun write(source: ByteBuffer): Int = throw NonWritableChannelException()

    override fun position(): Long = position

    override fun position(newPosition: Long): SeekableByteChannel {
        position = newPosition
        return this
    }

    override fun size(): Long {
        sizeCalls++
        return bytes.size.toLong()
    }

    override fun truncate(size: Long): SeekableByteChannel = throw NonWritableChannelException()

    override fun isOpen(): Boolean = true

    override fun close() {
    }

    // endregion Methods
}
