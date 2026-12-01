package com.prateekmahendrakar.metadatawiper.metadata.pdf

import com.prateekmahendrakar.metadatawiper.metadata.MalformedFileException
import com.prateekmahendrakar.metadatawiper.metadata.io.ChannelSlice
import com.prateekmahendrakar.metadatawiper.metadata.io.FileSpan
import java.io.OutputStream
import java.nio.ByteBuffer
import java.nio.channels.SeekableByteChannel

/*
 * Random access to a PDF through one 64 KB window, so the lexer's byte-at-a-time reads don't
 * each reach the channel (a cloud provider's descriptor is a round trip per read). Moving
 * backwards loads the window ending at the requested byte, so backward scans stay cheap too.
 */
class PdfInput(private val channel: SeekableByteChannel) {

    // region State

    val size: Long = channel.size()

    private val window = ByteBuffer.allocate(WINDOW_SIZE)
    private var windowStart = 0L
    private var windowLength = 0

    companion object {
        const val WINDOW_SIZE = 64 * 1024
        private const val SCAN_CHUNK_SIZE = 1024 * 1024
        private const val COPY_CHUNK_SIZE = 256 * 1024
    }

    // endregion State

    // region Methods

    // The byte at [offset] as 0–255, or -1 past the end.
    fun byteAt(offset: Long): Int {
        if (offset < 0 || offset >= size) {
            return -1
        }
        if (offset < windowStart || offset >= windowStart + windowLength) {
            load(if (offset < windowStart) maxOf(0, offset - WINDOW_SIZE + 1) else offset)
        }
        return window.get((offset - windowStart).toInt()).toInt() and 0xFF
    }

    fun readBytes(start: Long,
                  count: Int): ByteArray {
        if (start < 0 || count < 0 || start + count > size) {
            throw MalformedFileException("Read of $count bytes at $start runs past the end of the file ($size bytes)")
        }
        val buffer = ByteBuffer.allocate(count)
        channel.position(start)
        while (buffer.hasRemaining()) {
            if (channel.read(buffer) <= 0) {
                throw MalformedFileException("The file ended early at ${start + buffer.position()}")
            }
        }
        return buffer.array()
    }

    // Copies [span] in chunks straight from the channel, so a large image stream never sits in memory.
    fun copyTo(output: OutputStream,
               span: FileSpan) {
        if (span.start < 0 || span.end > size || span.length < 0) {
            throw MalformedFileException("Span $span runs past the end of the file ($size bytes)")
        }
        val buffer = ByteBuffer.allocate(minOf(span.length, COPY_CHUNK_SIZE.toLong()).toInt())
        var position = span.start
        while (position < span.end) {
            buffer.clear()
            buffer.limit(minOf(span.end - position, buffer.capacity().toLong()).toInt())
            channel.position(position)
            while (buffer.hasRemaining()) {
                if (channel.read(buffer) <= 0) {
                    throw MalformedFileException("The file ended early at ${position + buffer.position()}")
                }
            }
            output.write(buffer.array(), 0, buffer.position())
            position += buffer.position()
        }
    }

    // A channel over [span] only, for handing an embedded file (a JPEG image) to another reader.
    fun slice(span: FileSpan): SeekableByteChannel = ChannelSlice(channel, span)

    fun startsWith(offset: Long,
                   pattern: ByteArray): Boolean {
        return pattern.indices.all { byteAt(offset + it) == (pattern[it].toInt() and 0xFF) }
    }

    // The last match of [pattern] that starts in [from, until), or -1.
    fun lastIndexOf(pattern: ByteArray,
                    from: Long,
                    until: Long): Long {
        var offset = minOf(until, size - pattern.size + 1) - 1
        while (offset >= maxOf(from, 0)) {
            if (startsWith(offset, pattern)) {
                return offset
            }
            offset--
        }
        return -1
    }

    /*
     * The first match of [pattern] that starts at or after [from], or -1. Most searches end
     * within a few bytes (a stream whose /Length is slightly off), so the window is searched
     * before whole-file chunks are read.
     */
    fun indexOf(pattern: ByteArray,
                from: Long): Long {
        val windowEnd = minOf(size, maxOf(from, 0) + WINDOW_SIZE)
        var offset = maxOf(from, 0)
        while (offset + pattern.size <= windowEnd) {
            if (startsWith(offset, pattern)) {
                return offset
            }
            offset++
        }
        if (windowEnd >= size) {
            return -1
        }
        var found = -1L
        scan(pattern, offset) {
            found = it
            false
        }
        return found
    }

    /*
     * Calls [onMatch] with the offset of each match of [pattern] from [from] to the end, in
     * order, until it returns false. Reads in 1 MB chunks straight from the channel rather than
     * through the window, because this is how whole-file scans are done.
     */
    fun scan(pattern: ByteArray,
             from: Long,
             onMatch: (Long) -> Boolean) {
        val overlap = pattern.size - 1
        val chunk = ByteBuffer.allocate(SCAN_CHUNK_SIZE + overlap)
        var chunkStart = maxOf(from, 0)
        while (chunkStart < size) {
            val count = minOf(chunk.capacity().toLong(), size - chunkStart).toInt()
            chunk.clear()
            chunk.limit(count)
            channel.position(chunkStart)
            while (chunk.hasRemaining()) {
                if (channel.read(chunk) <= 0) {
                    throw MalformedFileException("The file ended early at ${chunkStart + chunk.position()}")
                }
            }
            val bytes = chunk.array()
            val lastStart = count - pattern.size
            for (index in 0..lastStart) {
                if (matchesAt(bytes, index, pattern) && onMatch(chunkStart + index) == false) {
                    return
                }
            }
            if (chunkStart + count >= size) {
                return
            }
            chunkStart += count - overlap
        }
    }

    private fun matchesAt(bytes: ByteArray,
                          index: Int,
                          pattern: ByteArray): Boolean {
        if (bytes[index] != pattern[0]) {
            return false
        }
        for (patternIndex in 1 until pattern.size) {
            if (bytes[index + patternIndex] != pattern[patternIndex]) {
                return false
            }
        }
        return true
    }

    private fun load(start: Long) {
        window.clear()
        window.limit(minOf(WINDOW_SIZE.toLong(), size - start).toInt())
        channel.position(start)
        while (window.hasRemaining()) {
            if (channel.read(window) <= 0) {
                throw MalformedFileException("The file ended early at ${start + window.position()}")
            }
        }
        windowStart = start
        windowLength = window.position()
    }

    // endregion Methods
}
