package com.prateekmahendrakar.metadatawiper.metadata.io

import java.nio.ByteBuffer
import java.nio.channels.ClosedChannelException
import java.nio.channels.NonWritableChannelException
import java.nio.channels.SeekableByteChannel

/*
 * A read-only view of [span] in [parent], so a reader written for a whole file can parse an
 * embedded one (an `id3 ` chunk in a WAV, an ID3 tag's frames). Positions are relative to the
 * span. Each read moves the parent's position, so the two can't be used at the same time, and
 * closing the slice leaves the parent open.
 */
class ChannelSlice(private val parent: SeekableByteChannel,
                   private val span: FileSpan) : SeekableByteChannel {

    // region State

    private var position = 0L
    private var open = true

    // endregion State

    init {
        require(span.start >= 0 && span.end >= span.start) { "Invalid slice $span" }
        require(span.end <= parent.size()) { "Slice $span runs past the end of the channel (${parent.size()} bytes)" }
    }

    // region Methods

    override fun read(destination: ByteBuffer): Int {
        requireOpen()
        val left = span.length - position
        if (left <= 0) {
            return -1
        }
        if (destination.hasRemaining() == false) {
            return 0
        }

        val window = destination.duplicate()
        window.limit(window.position() + minOf(left, window.remaining().toLong()).toInt())
        parent.position(span.start + position)
        val count = parent.read(window)
        if (count > 0) {
            destination.position(window.position())
            position += count
        }
        return count
    }

    override fun write(source: ByteBuffer): Int = throw NonWritableChannelException()

    override fun position(): Long {
        requireOpen()
        return position
    }

    override fun position(newPosition: Long): SeekableByteChannel {
        requireOpen()
        require(newPosition >= 0) { "Position $newPosition is negative" }
        position = newPosition
        return this
    }

    override fun size(): Long {
        requireOpen()
        return span.length
    }

    override fun truncate(size: Long): SeekableByteChannel = throw NonWritableChannelException()

    override fun isOpen(): Boolean = open && parent.isOpen

    override fun close() {
        open = false
    }

    private fun requireOpen() {
        if (isOpen() == false) {
            throw ClosedChannelException()
        }
    }

    // endregion Methods
}
