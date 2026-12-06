package com.prateekmahendrakar.metadatawiper.metadata.audiotag

import com.prateekmahendrakar.metadatawiper.metadata.MalformedFileException
import com.prateekmahendrakar.metadatawiper.metadata.io.BinaryReader
import com.prateekmahendrakar.metadatawiper.metadata.io.ByteArrayChannel
import com.prateekmahendrakar.metadatawiper.metadata.io.ChannelSlice
import com.prateekmahendrakar.metadatawiper.metadata.io.FileSpan
import java.io.ByteArrayOutputStream
import java.nio.channels.SeekableByteChannel

/*
 * Reads ID3v2.2–2.4 tags: where they are, and what their frames say. A tag's span comes from
 * its header alone, so a tag whose frames can't be walked is still found, and still cut.
 * Frame payloads are skipped, apart from a preview of each for the report, so multi-megabyte
 * cover art is never loaded.
 */
class Id3v2Reader(private val channel: SeekableByteChannel) {

    // region State

    private val reader = BinaryReader(channel)

    companion object {
        const val MAX_LEADING_TAGS = 8

        // A tag with tag-wide unsynchronisation (v2.2, v2.3) has to be reversed in memory before its frames can be walked.
        const val MAX_UNSYNCHRONISED_TAG_LENGTH = 16L * 1024 * 1024
        const val MAX_FRAMES = 4096
        const val PREVIEW_LENGTH = 64 * 1024
        const val REWRITE_PADDING_LENGTH = 10

        private const val V22_FRAME_HEADER_SIZE = 6
        private const val FRAME_HEADER_SIZE = 10
        private const val MIN_V24_EXTENDED_HEADER_SIZE = 6L

        private const val V23_FLAG_COMPRESSION = 0x80
        private const val V23_FLAG_ENCRYPTION = 0x40
        private const val V23_FLAG_GROUPING = 0x20
        private const val V24_FLAG_GROUPING = 0x40
        private const val V24_FLAG_COMPRESSION = 0x08
        private const val V24_FLAG_ENCRYPTION = 0x04
        private const val V24_FLAG_UNSYNCHRONISATION = 0x02
        private const val V24_FLAG_DATA_LENGTH = 0x01
    }

    // endregion State

    // region Methods

    // The header at [position], or null when no valid ID3v2 header starts there.
    fun headerAt(position: Long): Id3v2Header? {
        if (position < 0 || reader.size - position < Id3v2Header.SIZE) {
            return null
        }
        reader.seek(position)
        return Id3v2Header.parse(reader.readBytes(Id3v2Header.SIZE))
    }

    // Tags stacked at the start of the file, at most MAX_LEADING_TAGS of them.
    fun leadingTagSpans(): List<FileSpan> {
        val spans = mutableListOf<FileSpan>()
        var position = 0L
        while (spans.size < MAX_LEADING_TAGS) {
            val header = headerAt(position) ?: break
            val end = position + header.totalLength
            if (end > reader.size) {
                throw MalformedFileException("ID3v2 tag at offset $position runs past the end of the file")
            }
            spans += FileSpan(position, end)
            position = end
        }
        return spans
    }

    fun read(start: Long): Id3Tag {
        val opened = open(start)
        return Id3Tag(opened.span, opened.header.majorVersion, opened.walk?.frames?.map { it.frame }.orEmpty(), isDamaged = opened.walk?.isComplete != true)
    }

    /*
     * A new tag of the same version holding only the frames [keep] returns a payload for, in
     * their original order, with no extended header, footer or flags. Only plain frames are
     * offered; [keep] gets each one's index in Id3Tag.frames and a way to load its whole
     * payload. Null when nothing is kept, or when the tag is damaged: its frames can't all be
     * told apart, so nothing in it is kept.
     */
    fun rewrite(start: Long,
                keep: (index: Int, frame: Id3Frame, payload: () -> ByteArray) -> ByteArray?): ByteArray? {
        val opened = open(start)
        val walk = opened.walk ?: return null
        val body = opened.body ?: return null
        if (walk.isComplete == false) {
            return null
        }

        val majorVersion = opened.header.majorVersion
        val frames = ByteArrayOutputStream()
        for ([index, walked] in walk.frames.withIndex()) {
            if (walked.frame.isPlain == false) {
                continue
            }
            val payload = keep(index, walked.frame) {
                body.seek(walked.payloadStart)
                body.readBytes(walked.frame.size.toInt())
            } ?: continue
            frames.write(frameHeader(majorVersion, walked.rawId, payload.size.toLong()))
            frames.write(payload)
        }
        if (frames.size() == 0) {
            return null
        }
        /*
         * Readers that guess iTunes-style frame sizes look for another frame header after each
         * frame, so a little padding follows, as long as the tag doesn't outgrow the original:
         * a cleaned file must never be larger than the file it came from.
         */
        val spare = opened.span.length - Id3v2Header.SIZE - frames.size()
        frames.write(ByteArray(minOf(spare, REWRITE_PADDING_LENGTH.toLong()).coerceAtLeast(0).toInt()))
        val header = byteArrayOf('I'.code.toByte(), 'D'.code.toByte(), '3'.code.toByte(), majorVersion.toByte(), 0, 0)
        return header + Synchsafe.encode(frames.size().toLong()) + frames.toByteArray()
    }

    private fun open(start: Long): OpenedTag {
        val header = headerAt(start) ?: throw MalformedFileException("No ID3v2 tag at offset $start")
        val span = FileSpan(start, start + header.totalLength)
        if (span.end > reader.size) {
            throw MalformedFileException("ID3v2 tag at offset $start runs past the end of the file")
        }
        if (header.isCompressed || header.hasUnknownFlags) {
            return OpenedTag(header, span, null, null)
        }

        val body = bodyOf(header, FileSpan(start + Id3v2Header.SIZE, start + Id3v2Header.SIZE + header.bodyLength))
                   ?: return OpenedTag(header, span, null, null)
        val framesStart = framesStart(header, body) ?: return OpenedTag(header, span, body, null)
        var walk = walk(header, body, framesStart, synchsafeSizes = header.majorVersion == 4)

        // iTunes wrote plain frame sizes into v2.4 tags; other taggers fall back to them the same way.
        if (walk.isComplete == false && header.majorVersion == 4) {
            val plain = walk(header, body, framesStart, synchsafeSizes = false)
            if (plain.isComplete) {
                walk = plain
            }
        }
        return OpenedTag(header, span, body, walk)
    }

    // A rewritten v2.4 tag always gets synchsafe sizes, whatever the original used.
    private fun frameHeader(majorVersion: Int,
                            id: String,
                            size: Long): ByteArray {
        val idBytes = id.toByteArray(Charsets.ISO_8859_1)
        return when (majorVersion) {
            2 -> idBytes + byteArrayOf((size shr 16).toByte(), (size shr 8).toByte(), size.toByte())
            3 -> idBytes + byteArrayOf((size shr 24).toByte(), (size shr 16).toByte(), (size shr 8).toByte(), size.toByte(), 0, 0)
            else -> idBytes + Synchsafe.encode(size) + byteArrayOf(0, 0)
        }
    }

    private fun bodyOf(header: Id3v2Header,
                       bodySpan: FileSpan): BinaryReader? {
        if (header.isUnsynchronised && header.majorVersion < 4) {
            if (bodySpan.length > MAX_UNSYNCHRONISED_TAG_LENGTH) {
                return null
            }
            reader.seek(bodySpan.start)
            return BinaryReader(ByteArrayChannel(Unsynchronisation.reverse(reader.readBytes(bodySpan.length.toInt()))))
        }
        return BinaryReader(ChannelSlice(channel, bodySpan))
    }

    // Where the frames start, after any extended header; null when the extended header doesn't fit.
    private fun framesStart(header: Id3v2Header,
                            body: BinaryReader): Long? {
        if (header.hasExtendedHeader == false) {
            return 0
        }
        if (body.size < 4) {
            return null
        }
        body.seek(0)
        val sizeBytes = body.readBytes(4)
        val end = if (header.majorVersion == 4) {
            val size = Synchsafe.decode(sizeBytes) ?: return null
            if (size < MIN_V24_EXTENDED_HEADER_SIZE) {
                return null
            }
            size
        } else {
            4 + readU32(sizeBytes)
        }
        return if (end <= body.size) end else null
    }

    private fun walk(header: Id3v2Header,
                     body: BinaryReader,
                     framesStart: Long,
                     synchsafeSizes: Boolean): FrameWalk {
        val frameHeaderSize = if (header.majorVersion == 2) V22_FRAME_HEADER_SIZE else FRAME_HEADER_SIZE
        val idLength = if (header.majorVersion == 2) 3 else 4
        val frames = mutableListOf<WalkedFrame>()
        var position = framesStart
        while (body.size - position >= frameHeaderSize) {
            body.seek(position)
            val frameHeader = body.readBytes(frameHeaderSize)
            // Padding fills the rest of the tag with zeros.
            if (frameHeader[0] == 0.toByte()) {
                break
            }
            val id = String(frameHeader, 0, idLength, Charsets.ISO_8859_1)
            if (isValidFrameId(id) == false || frames.size == MAX_FRAMES) {
                return FrameWalk(frames, isComplete = false)
            }
            val size = frameSize(frameHeader, idLength, header.majorVersion, synchsafeSizes) ?: return FrameWalk(frames, isComplete = false)
            val payloadStart = position + frameHeaderSize
            if (size > body.size - payloadStart) {
                return FrameWalk(frames, isComplete = false)
            }
            val flags = if (header.majorVersion == 2) 0 else frameHeader[9].toInt() and 0xFF
            frames += WalkedFrame(frame(header, body, Id3FrameDecoder.canonicalId(id), size, payloadStart, flags), id, payloadStart)
            position = payloadStart + size
        }
        return FrameWalk(frames, isComplete = true)
    }

    private fun frameSize(frameHeader: ByteArray,
                          idLength: Int,
                          majorVersion: Int,
                          synchsafeSizes: Boolean): Long? {
        if (majorVersion == 2) {
            return (frameHeader[3].toLong() and 0xFF shl 16) or (frameHeader[4].toLong() and 0xFF shl 8) or (frameHeader[5].toLong() and 0xFF)
        }
        val sizeBytes = frameHeader.copyOfRange(idLength, idLength + 4)
        return if (synchsafeSizes) Synchsafe.decode(sizeBytes) else readU32(sizeBytes)
    }

    // Format flags can put extra bytes before the payload, or make it unreadable (compressed, encrypted).
    private fun frame(header: Id3v2Header,
                      body: BinaryReader,
                      id: String,
                      size: Long,
                      payloadStart: Long,
                      flags: Int): Id3Frame {
        var prefixLength = 0
        val isOpaque: Boolean
        var isUnsynchronised = false
        when (header.majorVersion) {
            3 -> {
                if (flags and V23_FLAG_COMPRESSION != 0) {
                    prefixLength += 4
                }
                if (flags and V23_FLAG_ENCRYPTION != 0) {
                    prefixLength += 1
                }
                if (flags and V23_FLAG_GROUPING != 0) {
                    prefixLength += 1
                }
                isOpaque = flags and (V23_FLAG_COMPRESSION or V23_FLAG_ENCRYPTION) != 0
            }
            4 -> {
                if (flags and V24_FLAG_GROUPING != 0) {
                    prefixLength += 1
                }
                if (flags and V24_FLAG_ENCRYPTION != 0) {
                    prefixLength += 1
                }
                if (flags and V24_FLAG_DATA_LENGTH != 0) {
                    prefixLength += 4
                }
                isOpaque = flags and (V24_FLAG_COMPRESSION or V24_FLAG_ENCRYPTION) != 0
                isUnsynchronised = header.isUnsynchronised || flags and V24_FLAG_UNSYNCHRONISATION != 0
            }
            else -> isOpaque = false
        }
        val isPlain = flags == 0 && (header.majorVersion < 4 || header.isUnsynchronised == false)
        if (isOpaque || prefixLength > size) {
            return Id3Frame(id, size, isPlain = isPlain)
        }

        body.seek(payloadStart + prefixLength)
        val preview = body.readBytes(minOf(size - prefixLength, PREVIEW_LENGTH.toLong()).toInt())
        val payload = if (isUnsynchronised) Unsynchronisation.reverse(preview) else preview
        return Id3FrameDecoder.decode(id, size, payload, header.majorVersion).copy(isPlain = isPlain)
    }

    private fun isValidFrameId(id: String): Boolean = id.all { it in 'A'..'Z' || it in '0'..'9' }

    private fun readU32(bytes: ByteArray): Long {
        return (bytes[0].toLong() and 0xFF shl 24) or (bytes[1].toLong() and 0xFF shl 16) or
               (bytes[2].toLong() and 0xFF shl 8) or (bytes[3].toLong() and 0xFF)
    }

    // endregion Methods

    private class FrameWalk(val frames: List<WalkedFrame>,
                            val isComplete: Boolean)

    // [rawId] is the ID as stored, which differs from the frame's for v2.2; [payloadStart] is in the tag body.
    private class WalkedFrame(val frame: Id3Frame,
                              val rawId: String,
                              val payloadStart: Long)

    // [body] is null when the tag can't be read at all, and [walk] when its frames can't be found.
    private class OpenedTag(val header: Id3v2Header,
                            val span: FileSpan,
                            val body: BinaryReader?,
                            val walk: FrameWalk?)
}
