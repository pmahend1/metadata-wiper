package com.prateekmahendrakar.metadatawiper.verify

import android.media.MediaDataSource
import java.nio.channels.SeekableByteChannel

// Lets the media framework read the original through the channel the use case already has. The channel stays the caller's to close.
class ChannelMediaDataSource(channel: SeekableByteChannel) : MediaDataSource() {

    // region State

    private val reader = CachedChannelReader(channel)

    // endregion State

    // region Methods

    // The framework may call from its own threads, and the reader isn't thread-safe.
    @Synchronized
    override fun readAt(position: Long,
                        buffer: ByteArray,
                        offset: Int,
                        size: Int): Int = reader.read(position, buffer, offset, size)

    override fun getSize(): Long = reader.size

    override fun close() {
    }

    // endregion Methods
}
