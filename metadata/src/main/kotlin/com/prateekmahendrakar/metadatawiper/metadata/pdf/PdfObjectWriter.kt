package com.prateekmahendrakar.metadatawiper.metadata.pdf

import java.io.ByteArrayOutputStream
import java.io.OutputStream

/*
 * PDF syntax for direct objects, with every token separated by a space. Names keep their
 * escapes as the file wrote them, and strings their literal or hex form. References go
 * through [numberOf]; 0 means the target isn't written, so the reference becomes null.
 */
class PdfObjectWriter(private val numberOf: (PdfReference) -> Int) {

    // region State

    private companion object {
        private val hexDigits = "0123456789ABCDEF".toByteArray(Charsets.US_ASCII)
    }

    // endregion State

    // region Methods

    fun toBytes(value: PdfObject): ByteArray {
        val output = ByteArrayOutputStream()
        write(value, output)
        return output.toByteArray()
    }

    // A stream's dictionary, with [lengthText] ("1234" or "12 0 R") added as its /Length.
    fun streamDictionary(dictionary: PdfDictionary,
                         lengthText: String): ByteArray {
        val output = ByteArrayOutputStream()
        output.write(ascii("<<"))
        writeEntries(dictionary, output)
        output.write(ascii(" /Length $lengthText >>"))
        return output.toByteArray()
    }

    // Nesting is bounded by the parser's MAX_DEPTH, so this recursion is too.
    private fun write(value: PdfObject,
                      output: OutputStream) {
        when (value) {
            PdfNull -> output.write(ascii("null"))
            is PdfBoolean -> output.write(ascii(value.value.toString()))
            is PdfNumber -> output.write(ascii(value.text))
            is PdfName -> {
                output.write('/'.code)
                output.write(value.raw)
            }
            is PdfString -> if (value.isHex) writeHex(value.bytes, output) else writeLiteral(value.bytes, output)
            is PdfReference -> {
                val number = numberOf(value)
                output.write(ascii(if (number == 0) "null" else "$number 0 R"))
            }
            is PdfArray -> {
                output.write('['.code)
                value.items.forEachIndexed { index, item ->
                    if (index > 0) {
                        output.write(' '.code)
                    }
                    write(item, output)
                }
                output.write(']'.code)
            }
            is PdfDictionary -> {
                output.write(ascii("<<"))
                writeEntries(value, output)
                output.write(ascii(" >>"))
            }
            is PdfStream -> throw IllegalArgumentException("A stream can only be written as an indirect object")
        }
    }

    private fun writeEntries(dictionary: PdfDictionary,
                             output: OutputStream) {
        for ((key, value) in dictionary.entries) {
            output.write(' '.code)
            write(key, output)
            output.write(' '.code)
            write(value, output)
        }
    }

    // A carriage return is escaped, because a reader turns a bare one inside a string into a line feed.
    private fun writeLiteral(bytes: ByteArray,
                             output: OutputStream) {
        output.write('('.code)
        for (byte in bytes) {
            when (val value = byte.toInt() and 0xFF) {
                '('.code, ')'.code, '\\'.code -> {
                    output.write('\\'.code)
                    output.write(value)
                }
                '\r'.code -> output.write(ascii("\\r"))
                else -> output.write(value)
            }
        }
        output.write(')'.code)
    }

    private fun writeHex(bytes: ByteArray,
                         output: OutputStream) {
        output.write('<'.code)
        for (byte in bytes) {
            val value = byte.toInt() and 0xFF
            output.write(hexDigits[value shr 4].toInt())
            output.write(hexDigits[value and 0x0F].toInt())
        }
        output.write('>'.code)
    }

    private fun ascii(text: String): ByteArray = text.toByteArray(Charsets.ISO_8859_1)

    // endregion Methods
}
