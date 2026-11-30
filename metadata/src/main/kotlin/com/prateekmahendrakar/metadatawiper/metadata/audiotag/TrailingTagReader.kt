package com.prateekmahendrakar.metadatawiper.metadata.audiotag

import com.prateekmahendrakar.metadatawiper.metadata.MalformedFileException
import com.prateekmahendrakar.metadatawiper.metadata.io.BinaryReader
import com.prateekmahendrakar.metadatawiper.metadata.io.FileSpan
import java.nio.ByteOrder
import java.nio.channels.SeekableByteChannel

/*
 * Peels tags off the end of an audio file, last first, until nothing more matches. Taggers
 * write them as `[audio][APE][Lyrics3][ID3v1]`, but any order is accepted. No tag may reach
 * before the given audio start, so a tag can't swallow the leading ID3v2 tag or the header.
 */
class TrailingTagReader(private val channel: SeekableByteChannel) {

    // region State

    private val reader = BinaryReader(channel)

    companion object {
        const val MAX_TAGS = 16

        private const val ID3V1_SIZE = 128L
        private const val ID3V1_COMMENT_START = 97
        private const val ID3V11_TRACK_MARKER = 125
        private const val ID3V11_TRACK = 126
        private const val ID3V1_GENRE = 127
        private const val NO_GENRE = 255
        private const val ENHANCED_TAG_SIZE = 227L

        private const val APE_FOOTER_SIZE = 32L
        private const val APE_VERSION_1 = 1000L
        private const val APE_VERSION_2 = 2000L
        private const val APE_FLAG_HAS_HEADER = 0x80000000L
        private const val APE_FLAG_IS_HEADER = 0x20000000L
        private const val APE_ITEM_TYPE_BINARY = 1L
        private const val APE_ITEM_HEADER_SIZE = 8L
        private const val APE_MIN_KEY_LENGTH = 2
        private const val APE_MAX_KEY_LENGTH = 255

        private const val LYRICS3_BEGIN = "LYRICSBEGIN"
        private const val LYRICS3V1_END = "LYRICSEND"
        private const val LYRICS3V2_END = "LYRICS200"
        private const val LYRICS3V1_MAX_LYRICS_LENGTH = 5100
        private const val LYRICS3V2_SIZE_DIGITS = 6
        private const val LYRICS3V2_FIELD_ID_LENGTH = 3
        private const val LYRICS3V2_FIELD_SIZE_DIGITS = 5
        private const val LYRICS3V2_INDICATIONS = "IND"

        private const val APE_SIGNATURE = "APETAGEX"
        private const val ID3V1_SIGNATURE = "TAG"
        private const val ENHANCED_TAG_SIGNATURE = "TAG+"
        private const val VALUE_SEPARATOR = "; "

        private val lyrics3v2FrameIds = mapOf("LYR" to "USLT", "INF" to "COMM", "AUT" to "TEXT",
                                              "EAL" to "TALB", "EAR" to "TPE1", "ETT" to "TIT2")
    }

    // endregion State

    // region Methods

    fun read(audioStart: Long = 0): List<TrailingTag> {
        require(audioStart in 0..reader.size) { "Audio start $audioStart is outside the file (${reader.size} bytes)" }

        val tags = mutableListOf<TrailingTag>()
        var end = reader.size
        while (tags.size < MAX_TAGS) {
            val tag = tagEndingAt(end, audioStart) ?: break
            tags += tag
            end = tag.span.start

            // An Enhanced TAG is only ever written in front of an ID3v1 tag.
            if (tag.kind == TrailingTagKind.Id3v1) {
                val enhanced = enhancedTagEndingAt(end, audioStart) ?: continue
                tags += enhanced
                end = enhanced.span.start
            }
        }
        return tags
    }

    private fun tagEndingAt(end: Long,
                            floor: Long): TrailingTag? {
        return id3v1EndingAt(end, floor)
               ?: apeEndingAt(end, floor)
               ?: lyrics3v2EndingAt(end, floor)
               ?: lyrics3v1EndingAt(end, floor)
               ?: id3v2EndingAt(end, floor)
    }

    // region Id3v1

    private fun id3v1EndingAt(end: Long,
                              floor: Long): TrailingTag? {
        val start = end - ID3V1_SIZE
        val bytes = bytesAt(start, ID3V1_SIZE.toInt(), floor) ?: return null
        if (bytes.startsWith(ID3V1_SIGNATURE) == false) {
            return null
        }

        // ID3v1.1 steals the last two comment bytes for a NUL and the track number.
        val hasTrack = bytes[ID3V11_TRACK_MARKER] == 0.toByte() && bytes[ID3V11_TRACK] != 0.toByte()
        val commentEnd = if (hasTrack) ID3V11_TRACK_MARKER else ID3V1_GENRE
        val fields = listOfNotNull(field("TIT2", bytes, 3, 33),
                                   field("TPE1", bytes, 33, 63),
                                   field("TALB", bytes, 63, 93),
                                   field("TYER", bytes, 93, ID3V1_COMMENT_START),
                                   field("COMM", bytes, ID3V1_COMMENT_START, commentEnd),
                                   if (hasTrack) TagField("TRCK", (bytes[ID3V11_TRACK].toInt() and 0xFF).toString()) else null,
                                   genre(bytes[ID3V1_GENRE].toInt() and 0xFF))
        return TrailingTag(TrailingTagKind.Id3v1, FileSpan(start, end), fields)
    }

    private fun enhancedTagEndingAt(end: Long,
                                    floor: Long): TrailingTag? {
        val start = end - ENHANCED_TAG_SIZE
        val bytes = bytesAt(start, ENHANCED_TAG_SIZE.toInt(), floor) ?: return null
        if (bytes.startsWith(ENHANCED_TAG_SIGNATURE) == false) {
            return null
        }
        val fields = listOfNotNull(field("TIT2", bytes, 4, 64),
                                   field("TPE1", bytes, 64, 124),
                                   field("TALB", bytes, 124, 184),
                                   field("TCON", bytes, 185, 215))
        return TrailingTag(TrailingTagKind.EnhancedTag, FileSpan(start, end), fields)
    }

    private fun genre(index: Int): TagField? = if (index == NO_GENRE) null else TagField("TCON", index.toString())

    // endregion Id3v1

    // region Ape

    private fun apeEndingAt(end: Long,
                            floor: Long): TrailingTag? {
        val footerStart = end - APE_FOOTER_SIZE
        val footer = bytesAt(footerStart, APE_FOOTER_SIZE.toInt(), floor) ?: return null
        if (footer.startsWith(APE_SIGNATURE) == false) {
            return null
        }
        val version = littleEndianU32(footer, 8)
        val size = littleEndianU32(footer, 12)
        val itemCount = littleEndianU32(footer, 16)
        val flags = littleEndianU32(footer, 20)
        if (version != APE_VERSION_1 && version != APE_VERSION_2) {
            return null
        }
        if (flags and APE_FLAG_IS_HEADER != 0L || size < APE_FOOTER_SIZE || size > end - floor) {
            return null
        }

        // The size counts the items and the footer; an APEv2 header, when there is one, comes on top.
        val itemsStart = end - size
        val hasHeader = version == APE_VERSION_2 && flags and APE_FLAG_HAS_HEADER != 0L
        val start = if (hasHeader) itemsStart - APE_FOOTER_SIZE else itemsStart
        if (start < floor) {
            return null
        }
        if (hasHeader && bytesAt(start, APE_SIGNATURE.length, floor)?.startsWith(APE_SIGNATURE) != true) {
            return null
        }

        val items = apeItems(itemsStart, footerStart, itemCount, version)
        return TrailingTag(TrailingTagKind.Ape, FileSpan(start, end), items.fields, isDamaged = items.isComplete == false)
    }

    private fun apeItems(start: Long,
                         end: Long,
                         count: Long,
                         version: Long): FieldRead {
        reader.byteOrder = ByteOrder.LITTLE_ENDIAN
        val fields = mutableListOf<TagField>()
        var position = start
        for (index in 0 until count) {
            if (end - position < APE_ITEM_HEADER_SIZE) {
                return FieldRead(fields, isComplete = false)
            }
            reader.seek(position)
            val valueSize = reader.readU32()
            val itemFlags = reader.readU32()
            val keyStart = position + APE_ITEM_HEADER_SIZE
            val keyBytes = reader.readBytes(minOf(end - keyStart, APE_MAX_KEY_LENGTH + 1L).toInt())
            val keyLength = keyBytes.indexOf(0)
            if (keyLength !in APE_MIN_KEY_LENGTH..APE_MAX_KEY_LENGTH || keyBytes.take(keyLength).any { it !in 0x20..0x7E }) {
                return FieldRead(fields, isComplete = false)
            }
            val valueStart = keyStart + keyLength + 1
            if (valueSize > end - valueStart) {
                return FieldRead(fields, isComplete = false)
            }

            val isBinary = version == APE_VERSION_2 && (itemFlags ushr 1 and 0x3) == APE_ITEM_TYPE_BINARY
            val value = if (isBinary) null else utf8Values(valueStart, valueSize)
            fields += TagField(String(keyBytes, 0, keyLength, Charsets.US_ASCII), value)
            position = valueStart + valueSize
        }
        return FieldRead(fields, isComplete = true)
    }

    private fun utf8Values(start: Long,
                           length: Long): String? {
        reader.seek(start)
        val preview = reader.readBytes(minOf(length, Id3v2Reader.PREVIEW_LENGTH.toLong()).toInt())
        return String(preview, Charsets.UTF_8).split('\u0000')
                                              .filter { it.isNotEmpty() }
                                              .joinToString(VALUE_SEPARATOR)
                                              .ifEmpty { null }
    }

    // endregion Ape

    // region Lyrics3

    private fun lyrics3v2EndingAt(end: Long,
                                  floor: Long): TrailingTag? {
        val trailerLength = LYRICS3V2_SIZE_DIGITS + LYRICS3V2_END.length
        val trailer = bytesAt(end - trailerLength, trailerLength, floor) ?: return null
        if (String(trailer, LYRICS3V2_SIZE_DIGITS, LYRICS3V2_END.length, Charsets.ISO_8859_1) != LYRICS3V2_END) {
            return null
        }
        val size = digits(trailer, 0, LYRICS3V2_SIZE_DIGITS) ?: return null
        val fieldsEnd = end - trailerLength
        val start = fieldsEnd - size
        if (size < LYRICS3_BEGIN.length || start < floor) {
            return null
        }
        if (bytesAt(start, LYRICS3_BEGIN.length, floor)?.startsWith(LYRICS3_BEGIN) != true) {
            return null
        }

        val fields = lyrics3v2Fields(start + LYRICS3_BEGIN.length, fieldsEnd)
        return TrailingTag(TrailingTagKind.Lyrics3v2, FileSpan(start, end), fields.fields, isDamaged = fields.isComplete == false)
    }

    private fun lyrics3v2Fields(start: Long,
                                end: Long): FieldRead {
        val fieldHeaderLength = LYRICS3V2_FIELD_ID_LENGTH + LYRICS3V2_FIELD_SIZE_DIGITS
        val fields = mutableListOf<TagField>()
        var position = start
        while (position < end) {
            if (end - position < fieldHeaderLength) {
                return FieldRead(fields, isComplete = false)
            }
            reader.seek(position)
            val fieldHeader = reader.readBytes(fieldHeaderLength)
            val id = String(fieldHeader, 0, LYRICS3V2_FIELD_ID_LENGTH, Charsets.ISO_8859_1)
            val size = digits(fieldHeader, LYRICS3V2_FIELD_ID_LENGTH, LYRICS3V2_FIELD_SIZE_DIGITS)
            val valueStart = position + fieldHeaderLength
            if (id.all { it in 'A'..'Z' } == false || size == null || size > end - valueStart) {
                return FieldRead(fields, isComplete = false)
            }

            // IND only says which other fields are present.
            if (id != LYRICS3V2_INDICATIONS) {
                fields += TagField(lyrics3v2FrameIds[id] ?: id, latin1(valueStart, size))
            }
            position = valueStart + size
        }
        return FieldRead(fields, isComplete = true)
    }

    // Lyrics3 v1 has no size field: the lyrics run back to LYRICSBEGIN, at most 5,100 bytes earlier.
    private fun lyrics3v1EndingAt(end: Long,
                                  floor: Long): TrailingTag? {
        val endMarkerStart = end - LYRICS3V1_END.length
        val endMarker = bytesAt(endMarkerStart, LYRICS3V1_END.length, floor) ?: return null
        if (endMarker.startsWith(LYRICS3V1_END) == false) {
            return null
        }
        val windowLength = minOf(endMarkerStart - floor, (LYRICS3_BEGIN.length + LYRICS3V1_MAX_LYRICS_LENGTH).toLong()).toInt()
        val windowStart = endMarkerStart - windowLength
        val window = bytesAt(windowStart, windowLength, floor) ?: return null
        val beginIndex = String(window, Charsets.ISO_8859_1).lastIndexOf(LYRICS3_BEGIN)
        if (beginIndex < 0) {
            return null
        }
        val lyricsStart = windowStart + beginIndex + LYRICS3_BEGIN.length
        val lyrics = latin1(lyricsStart, endMarkerStart - lyricsStart)
        return TrailingTag(TrailingTagKind.Lyrics3v1, FileSpan(windowStart + beginIndex, end), listOfNotNull(lyrics?.let { TagField("USLT", it) }))
    }

    // endregion Lyrics3

    // region Id3v2

    private fun id3v2EndingAt(end: Long,
                              floor: Long): TrailingTag? {
        val footerBytes = bytesAt(end - Id3v2Header.SIZE, Id3v2Header.SIZE, floor) ?: return null
        val footer = Id3v2Header.parseFooter(footerBytes) ?: return null
        val start = end - footer.totalLength
        if (start < floor) {
            return null
        }
        val tag = try {
            Id3v2Reader(channel).read(start)
        } catch (_: MalformedFileException) {
            return null
        }
        if (tag.span.end != end) {
            return null
        }
        return TrailingTag(TrailingTagKind.Id3v2, tag.span, emptyList(), isDamaged = tag.isDamaged, id3Tag = tag)
    }

    // endregion Id3v2

    // Null when [count] bytes at [start] would reach before [floor] or past the end of the file.
    private fun bytesAt(start: Long,
                        count: Int,
                        floor: Long): ByteArray? {
        if (start < floor || count < 0 || start + count > reader.size) {
            return null
        }
        reader.seek(start)
        return reader.readBytes(count)
    }

    // Fixed-width Latin-1 text, cut at the first NUL and trimmed of the space padding some taggers use.
    private fun field(key: String,
                      bytes: ByteArray,
                      start: Int,
                      end: Int): TagField? {
        val raw = String(bytes, start, end - start, Charsets.ISO_8859_1)
        val text = raw.substringBefore('\u0000').trim()
        return if (text.isEmpty()) null else TagField(key, text)
    }

    private fun latin1(start: Long,
                       length: Long): String? {
        reader.seek(start)
        val preview = reader.readBytes(minOf(length, Id3v2Reader.PREVIEW_LENGTH.toLong()).toInt())
        return String(preview, Charsets.ISO_8859_1).trim().ifEmpty { null }
    }

    private fun digits(bytes: ByteArray,
                       start: Int,
                       count: Int): Long? {
        var value = 0L
        for (index in start until start + count) {
            val digit = bytes[index].toInt() - '0'.code
            if (digit !in 0..9) {
                return null
            }
            value = value * 10 + digit
        }
        return value
    }

    private fun littleEndianU32(bytes: ByteArray,
                                offset: Int): Long {
        return (bytes[offset].toLong() and 0xFF) or (bytes[offset + 1].toLong() and 0xFF shl 8) or
               (bytes[offset + 2].toLong() and 0xFF shl 16) or (bytes[offset + 3].toLong() and 0xFF shl 24)
    }

    private fun ByteArray.startsWith(signature: String): Boolean {
        if (size < signature.length) {
            return false
        }
        return signature.indices.all { this[it] == signature[it].code.toByte() }
    }

    // endregion Methods

    private class FieldRead(val fields: List<TagField>,
                            val isComplete: Boolean)
}
