package com.prateekmahendrakar.metadatawiper.wipe

import java.nio.ByteBuffer
import java.nio.channels.SeekableByteChannel
import kotlin.coroutines.cancellation.CancellationException

// Stops a read of a large file once [isCancelled] turns true, without handlers knowing about it.
class CancellableChannel(private val channel: SeekableByteChannel,
                         private val isCancelled: () -> Boolean) : SeekableByteChannel by channel {

    // region Methods

    override fun read(destination: ByteBuffer): Int {
        if (isCancelled()) {
            throw CancellationException("Read cancelled")
        }
        return channel.read(destination)
    }

    override fun position(newPosition: Long): SeekableByteChannel {
        channel.position(newPosition)
        return this
    }

    override fun truncate(size: Long): SeekableByteChannel {
        channel.truncate(size)
        return this
    }

    // endregion Methods
}
