package com.prateekmahendrakar.metadatawiper.metadata.audiotag

import java.nio.ByteBuffer
import java.nio.ByteOrder

/*
 * Parses a Vorbis comment body: what follows the `\x03vorbis` or `OpusTags` prefix in Ogg,
 * and the whole of a FLAC VORBIS_COMMENT block. Lengths are checked against the bytes given,
 * and a comment that doesn't add up comes back damaged rather than as an exception: it's
 * removed whether or not it can be listed.
 */
object VorbisCommentReader {

    // region State

    private const val LENGTH_SIZE = 4
    private const val SEPARATOR = '='.code.toByte()

    // endregion State

    // region Methods

    fun read(body: ByteArray): VorbisComment {
        val buffer = ByteBuffer.wrap(body).order(ByteOrder.LITTLE_ENDIAN)
        val vendor = readEntry(buffer) ?: return VorbisComment("", emptyList(), isDamaged = true, length = buffer.position())
        if (buffer.remaining() < LENGTH_SIZE) {
            return VorbisComment(text(vendor), emptyList(), isDamaged = true, length = buffer.position())
        }
        val count = buffer.int.toLong() and 0xFFFFFFFFL
        val fields = mutableListOf<VorbisCommentField>()
        while (fields.size < count) {
            val entry = readEntry(buffer) ?: return VorbisComment(text(vendor), fields, isDamaged = true, length = buffer.position())
            val separator = entry.indexOf(SEPARATOR)
            if (separator == -1) {
                return VorbisComment(text(vendor), fields, isDamaged = true, length = buffer.position())
            }
            val name = String(entry, 0, separator, Charsets.US_ASCII).uppercase()
            fields += VorbisCommentField(name, text(entry.copyOfRange(separator + 1, entry.size)), entry)
        }
        return VorbisComment(text(vendor), fields, isDamaged = false, length = buffer.position())
    }

    // The bytes of the comment [vendor] and [entries] make, as read expects them.
    fun write(vendor: ByteArray,
              entries: List<ByteArray>): ByteArray {
        val buffer = ByteBuffer.allocate(LENGTH_SIZE * (2 + entries.size) + vendor.size + entries.sumOf { it.size })
                               .order(ByteOrder.LITTLE_ENDIAN)
        buffer.putInt(vendor.size).put(vendor).putInt(entries.size)
        for (entry in entries) {
            buffer.putInt(entry.size).put(entry)
        }
        return buffer.array()
    }

    private fun readEntry(buffer: ByteBuffer): ByteArray? {
        if (buffer.remaining() < LENGTH_SIZE) {
            return null
        }
        val length = buffer.int.toLong() and 0xFFFFFFFFL
        if (length > buffer.remaining()) {
            return null
        }
        val entry = ByteArray(length.toInt())
        buffer.get(entry)
        return entry
    }

    private fun text(bytes: ByteArray): String = String(bytes, Charsets.UTF_8)

    // endregion Methods
}
