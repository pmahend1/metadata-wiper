package com.prateekmahendrakar.metadatawiper.metadata.pdf

import java.time.DateTimeException
import java.time.LocalDateTime
import java.time.ZoneOffset
import java.time.format.DateTimeFormatter

// Decodes PDF text strings (ISO 32000-2 §7.9.2) and dates (§7.9.4) for display.
object PdfText {

    // region State

    private val utf16Mark = byteArrayOf(0xFE.toByte(), 0xFF.toByte())
    private val utf8Mark = byteArrayOf(0xEF.toByte(), 0xBB.toByte(), 0xBF.toByte())

    // PDFDocEncoding differs from ISO-8859-1 only at 0x18–0x1F and 0x80–0xA0 (Annex D).
    private val pdfDocEncodingDifferences = mapOf(
        0x18 to '˘', 0x19 to 'ˇ', 0x1A to 'ˆ', 0x1B to '˙',
        0x1C to '˝', 0x1D to '˛', 0x1E to '˚', 0x1F to '˜',
        0x80 to '•', 0x81 to '†', 0x82 to '‡', 0x83 to '…',
        0x84 to '—', 0x85 to '–', 0x86 to 'ƒ', 0x87 to '⁄',
        0x88 to '‹', 0x89 to '›', 0x8A to '−', 0x8B to '‰',
        0x8C to '„', 0x8D to '“', 0x8E to '”', 0x8F to '‘',
        0x90 to '’', 0x91 to '‚', 0x92 to '™', 0x93 to 'ﬁ',
        0x94 to 'ﬂ', 0x95 to 'Ł', 0x96 to 'Œ', 0x97 to 'Š',
        0x98 to 'Ÿ', 0x99 to 'Ž', 0x9A to 'ı', 0x9B to 'ł',
        0x9C to 'œ', 0x9D to 'š', 0x9E to 'ž', 0xA0 to '€'
    )

    // D:YYYYMMDDHHmmSSOHH'mm', where everything after the year may be left out.
    private val datePattern = Regex("""^D?:?(\d{4})(\d{2})?(\d{2})?(\d{2})?(\d{2})?(\d{2})?([Zz+\-])?(\d{2})?'?(\d{2})?'?""")

    // endregion State

    // region Methods

    fun decode(bytes: ByteArray): String {
        val text = when {
            bytes.startsWith(utf16Mark) -> String(bytes, utf16Mark.size, bytes.size - utf16Mark.size, Charsets.UTF_16BE)
            bytes.startsWith(utf8Mark) -> String(bytes, utf8Mark.size, bytes.size - utf8Mark.size, Charsets.UTF_8)
            else -> decodePdfDocEncoding(bytes)
        }
        // A language escape (U+001B, language code, U+001B) may sit inside UTF-16 text.
        return text.replace(Regex("\u001B[^\u001B]*\u001B"), "").trim { it.isWhitespace() || it == '\u0000' }
    }

    // ISO 8601 with the offset when the date has one, or the text as it is when it isn't a PDF date.
    fun formatDate(text: String): String {
        val match = datePattern.find(text.trim()) ?: return text.trim()
        val parts = match.groupValues
        val dateTime = try {
            LocalDateTime.of(parts[1].toInt(),
                             parts[2].ifEmpty { "01" }.toInt(),
                             parts[3].ifEmpty { "01" }.toInt(),
                             parts[4].ifEmpty { "00" }.toInt(),
                             parts[5].ifEmpty { "00" }.toInt(),
                             parts[6].ifEmpty { "00" }.toInt())
        } catch (_: DateTimeException) {
            return text.trim()
        }
        val local = dateTime.format(DateTimeFormatter.ISO_LOCAL_DATE_TIME)
        return when (parts[7]) {
            "" -> local
            "Z", "z" -> "${local}Z"
            else -> {
                val hours = parts[8].ifEmpty { "00" }.toInt()
                val minutes = parts[9].ifEmpty { "00" }.toInt()
                val offset = try {
                    ZoneOffset.ofHoursMinutes(if (parts[7] == "-") -hours else hours, if (parts[7] == "-") -minutes else minutes)
                } catch (_: DateTimeException) {
                    return local
                }
                dateTime.atOffset(offset).format(DateTimeFormatter.ISO_OFFSET_DATE_TIME)
            }
        }
    }

    private fun decodePdfDocEncoding(bytes: ByteArray): String {
        val characters = CharArray(bytes.size) {
            val byte = bytes[it].toInt() and 0xFF
            pdfDocEncodingDifferences[byte] ?: byte.toChar()
        }
        return String(characters)
    }

    private fun ByteArray.startsWith(prefix: ByteArray): Boolean {
        return size >= prefix.size && prefix.indices.all { this[it] == prefix[it] }
    }

    // endregion Methods
}
