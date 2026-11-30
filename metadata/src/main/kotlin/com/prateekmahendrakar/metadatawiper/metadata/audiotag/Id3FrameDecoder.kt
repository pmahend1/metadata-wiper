package com.prateekmahendrakar.metadatawiper.metadata.audiotag

import java.nio.charset.Charset

/*
 * Turns the start of a frame's payload into the fields the report shows. It's given at most
 * a preview of the payload, so values may be cut short, and malformed content gives null
 * fields rather than an exception: the tag is removed whether or not it can be listed.
 */
object Id3FrameDecoder {

    // region State

    private const val ENCODING_LATIN1 = 0
    private const val ENCODING_UTF16 = 1
    private const val ENCODING_UTF16BE = 2
    private const val ENCODING_UTF8 = 3
    private const val LANGUAGE_LENGTH = 3
    private const val V22_IMAGE_FORMAT_LENGTH = 3
    private const val VALUE_SEPARATOR = "; "

    private val v22FrameIds = mapOf("BUF" to "RBUF", "CNT" to "PCNT", "COM" to "COMM", "CRA" to "AENC",
                                    "ETC" to "ETCO", "EQU" to "EQUA", "GEO" to "GEOB", "IPL" to "IPLS",
                                    "LNK" to "LINK", "MCI" to "MCDI", "MLL" to "MLLT", "PIC" to "APIC",
                                    "POP" to "POPM", "REV" to "RVRB", "RVA" to "RVAD", "SLT" to "SYLT",
                                    "STC" to "SYTC", "TAL" to "TALB", "TBP" to "TBPM", "TCM" to "TCOM",
                                    "TCO" to "TCON", "TCR" to "TCOP", "TDA" to "TDAT", "TDY" to "TDLY",
                                    "TEN" to "TENC", "TFT" to "TFLT", "TIM" to "TIME", "TKE" to "TKEY",
                                    "TLA" to "TLAN", "TLE" to "TLEN", "TMT" to "TMED", "TOA" to "TOPE",
                                    "TOF" to "TOFN", "TOL" to "TOLY", "TOR" to "TORY", "TOT" to "TOAL",
                                    "TP1" to "TPE1", "TP2" to "TPE2", "TP3" to "TPE3", "TP4" to "TPE4",
                                    "TPA" to "TPOS", "TPB" to "TPUB", "TRC" to "TSRC", "TRD" to "TRDA",
                                    "TRK" to "TRCK", "TSI" to "TSIZ", "TSS" to "TSSE", "TT1" to "TIT1",
                                    "TT2" to "TIT2", "TT3" to "TIT3", "TXT" to "TEXT", "TXX" to "TXXX",
                                    "TYE" to "TYER", "UFI" to "UFID", "ULT" to "USLT", "WAF" to "WOAF",
                                    "WAR" to "WOAR", "WAS" to "WOAS", "WCM" to "WCOM", "WCP" to "WCOP",
                                    "WPB" to "WPUB", "WXX" to "WXXX")

    // endregion State

    // region Methods

    fun canonicalId(id: String): String = v22FrameIds[id] ?: id

    fun decode(id: String,
               size: Long,
               payload: ByteArray,
               majorVersion: Int): Id3Frame {
        val frame = Id3Frame(id, size)
        return try {
            when {
                id == "TXXX" || id == "WXXX" -> describedText(frame, payload, isUrl = id == "WXXX")
                id.startsWith("T") -> frame.copy(value = joinedText(payload))
                id.startsWith("W") -> frame.copy(value = latin1(payload, 0).text)
                id == "COMM" || id == "USLT" -> comment(frame, payload)
                id == "APIC" -> picture(frame, payload, majorVersion)
                id == "GEOB" -> embeddedFile(frame, payload)
                id == "POPM" -> frame.copy(value = latin1(payload, 0).text)
                id == "PRIV" || id == "UFID" || id == "CHAP" || id == "CTOC" -> frame.copy(description = latin1(payload, 0).text)
                else -> frame
            }
        } catch (_: IndexOutOfBoundsException) {
            frame
        }
    }

    // Text frames start with an encoding byte; v2.4 separates several values with NULs.
    private fun joinedText(payload: ByteArray): String? {
        if (payload.isEmpty()) {
            return null
        }
        val encoding = payload[0].toInt()
        val values = mutableListOf<String>()
        var offset = 1
        while (offset < payload.size) {
            val piece = terminated(payload, offset, encoding)
            piece.text?.let { values += it }
            offset = piece.next
        }
        return values.joinToString(VALUE_SEPARATOR).ifEmpty { null }
    }

    private fun describedText(frame: Id3Frame,
                              payload: ByteArray,
                              isUrl: Boolean): Id3Frame {
        val encoding = payload[0].toInt()
        val description = terminated(payload, 1, encoding)
        val value = if (isUrl) latin1(payload, description.next) else terminated(payload, description.next, encoding)
        return frame.copy(description = description.text, value = value.text)
    }

    private fun comment(frame: Id3Frame,
                        payload: ByteArray): Id3Frame {
        val encoding = payload[0].toInt()
        val description = terminated(payload, 1 + LANGUAGE_LENGTH, encoding)
        return frame.copy(description = description.text, value = terminated(payload, description.next, encoding).text)
    }

    // Where the image starts in a whole `APIC` payload, or null when the header fields don't fit.
    fun pictureDataOffset(payload: ByteArray,
                          majorVersion: Int): Int? {
        return try {
            val pictureTypeOffset = pictureTypeOffset(payload, majorVersion)
            val offset = terminated(payload, pictureTypeOffset + 1, payload[0].toInt()).next
            if (pictureTypeOffset < payload.size && offset <= payload.size) offset else null
        } catch (_: IndexOutOfBoundsException) {
            null
        }
    }

    private fun picture(frame: Id3Frame,
                        payload: ByteArray,
                        majorVersion: Int): Id3Frame {
        val encoding = payload[0].toInt()
        val pictureTypeOffset = pictureTypeOffset(payload, majorVersion)
        val pictureType = payload[pictureTypeOffset].toInt() and 0xFF
        val description = terminated(payload, pictureTypeOffset + 1, encoding)
        return frame.copy(description = description.text, pictureType = pictureType)
    }

    // v2.2's PIC names a 3-letter image format where later versions have a NUL-terminated MIME type.
    private fun pictureTypeOffset(payload: ByteArray,
                                  majorVersion: Int): Int {
        return if (majorVersion == 2) 1 + V22_IMAGE_FORMAT_LENGTH else latin1(payload, 1).next
    }

    private fun embeddedFile(frame: Id3Frame,
                             payload: ByteArray): Id3Frame {
        val encoding = payload[0].toInt()
        val mimeType = latin1(payload, 1)
        val fileName = terminated(payload, mimeType.next, encoding)
        val description = terminated(payload, fileName.next, encoding)
        return frame.copy(description = description.text, value = fileName.text)
    }

    private fun latin1(payload: ByteArray,
                       offset: Int): Piece = terminated(payload, offset, ENCODING_LATIN1)

    // A string up to its terminator (one NUL, or two on a 2-byte boundary for UTF-16) or the end of the payload.
    private fun terminated(payload: ByteArray,
                           offset: Int,
                           encoding: Int): Piece {
        val charset = charsetFor(encoding) ?: return Piece(null, payload.size)
        if (offset >= payload.size) {
            return Piece(null, payload.size)
        }
        val isWide = encoding == ENCODING_UTF16 || encoding == ENCODING_UTF16BE
        var end = offset
        if (isWide) {
            while (end + 1 < payload.size && (payload[end] != 0.toByte() || payload[end + 1] != 0.toByte())) {
                end += 2
            }
        } else {
            while (end < payload.size && payload[end] != 0.toByte()) {
                end++
            }
        }
        val textEnd = minOf(end, payload.size)
        val terminatorLength = if (isWide) 2 else 1
        val text = String(payload, offset, textEnd - offset, charset).trimEnd('\u0000').ifEmpty { null }
        return Piece(text, minOf(textEnd + terminatorLength, payload.size))
    }

    private fun charsetFor(encoding: Int): Charset? {
        return when (encoding) {
            ENCODING_LATIN1 -> Charsets.ISO_8859_1
            ENCODING_UTF16 -> Charsets.UTF_16
            ENCODING_UTF16BE -> Charsets.UTF_16BE
            ENCODING_UTF8 -> Charsets.UTF_8
            else -> null
        }
    }

    // endregion Methods

    private class Piece(val text: String?,
                        val next: Int)
}
