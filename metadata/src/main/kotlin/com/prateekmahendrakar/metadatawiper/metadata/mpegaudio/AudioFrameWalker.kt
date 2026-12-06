package com.prateekmahendrakar.metadatawiper.metadata.mpegaudio

import com.prateekmahendrakar.metadatawiper.metadata.FileFormat
import com.prateekmahendrakar.metadatawiper.metadata.MalformedFileException
import com.prateekmahendrakar.metadatawiper.metadata.audiotag.Id3v2Header
import com.prateekmahendrakar.metadatawiper.metadata.io.FileSpan
import java.nio.ByteBuffer
import java.nio.channels.SeekableByteChannel

/*
 * Follows MP3 or ADTS frame headers from the first frame to the end of the audio. Every frame
 * length is checked against the bytes left, so a corrupt header can't send the walk past the
 * end. After bytes that aren't a frame, the walk resynchronizes on the next header that's
 * followed by another one (or by the end of the audio), the same test detection uses.
 */
class AudioFrameWalker(private val channel: SeekableByteChannel,
                       private val format: FileFormat) {

    // region State

    private var block = ByteArray(0)
    private var blockStart = 0L
    private var firstMpeg: MpegAudioFrameHeader? = null
    private var firstAdts: AdtsFrameHeader? = null

    private val id3v1Signature = "TAG".toByteArray(Charsets.US_ASCII)

    private companion object {
        const val BLOCK_SIZE = 256 * 1024
        const val ID3V1_SIZE = 128L
    }

    // endregion State

    init {
        require(format == FileFormat.Mp3 || format == FileFormat.Aac) { "AudioFrameWalker doesn't walk $format" }
    }

    // region Methods

    fun walk(start: Long,
             end: Long): AudioFrameSpans {
        require(start in 0..end && end <= channel.size()) { "Audio span $start..$end is outside the file" }
        val first = bytesAt(start, AdtsFrameHeader.SIZE)
        if (format == FileFormat.Mp3) {
            firstMpeg = MpegAudioFrameHeader.parse(first)
        } else {
            firstAdts = AdtsFrameHeader.parse(first)
        }
        if (firstMpeg == null && firstAdts == null) {
            throw MalformedFileException("No $format frame at offset $start")
        }

        val tags = mutableListOf<FileSpan>()
        val gaps = mutableListOf<FileSpan>()
        var position = start
        var framesEnd = start
        while (position < end) {
            val length = frameLengthAt(position)
            if (length != null) {
                // A last frame cut short still starts with a valid header, so it's kept as audio.
                position = minOf(position + length, end)
                framesEnd = position
                continue
            }
            val tag = tagAt(position, end)
            val next = resync(tag?.end ?: (position + 1), end) ?: break
            if (tag != null) {
                tags += tag
            }
            if (next > (tag?.end ?: position)) {
                gaps += FileSpan(tag?.end ?: position, next)
            }
            position = next
        }
        val trailing = if (framesEnd < end) FileSpan(framesEnd, end) else null
        return AudioFrameSpans(FileSpan(start, framesEnd), tags, gaps, trailing)
    }

    // A frame that belongs to the stream, or null. Bitrate may change between frames; the stream's shape may not.
    private fun frameLengthAt(position: Long): Int? {
        val bytes = bytesAt(position, AdtsFrameHeader.SIZE)
        val mpeg = firstMpeg
        if (mpeg != null) {
            val header = MpegAudioFrameHeader.parse(bytes) ?: return null
            return if (mpeg.belongsToSameStream(header)) header.frameLength else null
        }
        val header = AdtsFrameHeader.parse(bytes) ?: return null
        return if (firstAdts?.belongsToSameStream(header) == true) header.frameLength else null
    }

    // An ID3v2 or ID3v1 tag between frames, as long as it ends inside the audio.
    private fun tagAt(position: Long,
                      end: Long): FileSpan? {
        val bytes = bytesAt(position, Id3v2Header.SIZE)
        val header = Id3v2Header.parse(bytes)
        if (header != null && header.totalLength <= end - position) {
            return FileSpan(position, position + header.totalLength)
        }
        val isId3v1 = bytes.size >= id3v1Signature.size && id3v1Signature.indices.all { bytes[it] == id3v1Signature[it] }
        if (isId3v1 && ID3V1_SIZE <= end - position) {
            return FileSpan(position, position + ID3V1_SIZE)
        }
        return null
    }

    // The next position from [from] where a frame starts and another frame, or the end of the audio, follows it.
    private fun resync(from: Long,
                       end: Long): Long? {
        var position = from
        while (position < end) {
            if (byteAt(position) == 0xFF) {
                val length = frameLengthAt(position)
                if (length != null && position + length <= end) {
                    val next = position + length
                    if (next == end || frameLengthAt(next) != null) {
                        return position
                    }
                }
            }
            position++
        }
        return null
    }

    private fun byteAt(position: Long): Int {
        if (position < blockStart || position >= blockStart + block.size) {
            fill(position)
        }
        val index = (position - blockStart).toInt()
        return if (index < block.size) block[index].toInt() and 0xFF else -1
    }

    // Up to [count] bytes at [position]; fewer near the end of the file.
    private fun bytesAt(position: Long,
                        count: Int): ByteArray {
        if (position < blockStart || position + count > blockStart + block.size) {
            fill(position)
        }
        val from = (position - blockStart).toInt()
        return block.copyOfRange(from, minOf(from + count, block.size))
    }

    private fun fill(position: Long) {
        val buffer = ByteBuffer.allocate(minOf(BLOCK_SIZE.toLong(), maxOf(0L, channel.size() - position)).toInt())
        channel.position(position)
        while (buffer.hasRemaining()) {
            if (channel.read(buffer) <= 0) {
                break
            }
        }
        block = buffer.array().copyOf(buffer.position())
        blockStart = position
    }

    // endregion Methods
}
