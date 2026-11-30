package com.prateekmahendrakar.metadatawiper.metadata.pdf

import com.prateekmahendrakar.metadatawiper.metadata.MalformedFileException
import java.io.ByteArrayOutputStream

// Splits PDF syntax into tokens from [position], skipping white space and comments.
class PdfLexer(private val input: PdfInput,
               var position: Long = 0) {

    // region State

    private companion object {
        // Strings and names this long are damage, not content; text in PDFs lives in streams.
        const val MAX_TOKEN_LENGTH = 16 * 1024 * 1024

        const val BACKSPACE = 0x08
        const val FORM_FEED = 0x0C
        const val LINE_FEED = 0x0A
        const val CARRIAGE_RETURN = 0x0D
    }

    // endregion State

    // region Methods

    fun next(): PdfToken {
        skipWhiteSpaceAndComments()
        val start = position
        val first = input.byteAt(position)
        if (first < 0) {
            return PdfToken(PdfTokenKind.EndOfFile, ByteArray(0), start)
        }
        return when (first.toChar()) {
            '/' -> readName(start)
            '(' -> readLiteralString(start)
            '[' -> delimiter(PdfTokenKind.ArrayStart, start, 1)
            ']' -> delimiter(PdfTokenKind.ArrayEnd, start, 1)
            '<' -> if (input.byteAt(position + 1) == '<'.code) {
                delimiter(PdfTokenKind.DictionaryStart, start, 2)
            } else {
                readHexString(start)
            }
            '>' -> if (input.byteAt(position + 1) == '>'.code) {
                delimiter(PdfTokenKind.DictionaryEnd, start, 2)
            } else {
                throw MalformedFileException("Unexpected '>' at $start")
            }
            ')', '{', '}' -> throw MalformedFileException("Unexpected '${first.toChar()}' at $start")
            else -> readRegular(start)
        }
    }

    // The next token without consuming it.
    fun peek(): PdfToken {
        val saved = position
        val token = next()
        position = saved
        return token
    }

    fun skipWhiteSpaceAndComments() {
        while (true) {
            val byte = input.byteAt(position)
            when {
                byte < 0 -> return
                PdfSyntax.isWhiteSpace(byte) -> position++
                byte == '%'.code -> skipToEndOfLine()
                else -> return
            }
        }
    }

    private fun skipToEndOfLine() {
        while (true) {
            val byte = input.byteAt(position)
            if (byte < 0 || byte == LINE_FEED || byte == CARRIAGE_RETURN) {
                return
            }
            position++
        }
    }

    private fun delimiter(kind: PdfTokenKind,
                          start: Long,
                          length: Int): PdfToken {
        position += length
        return PdfToken(kind, ByteArray(0), start)
    }

    private fun readRegular(start: Long): PdfToken {
        val bytes = ByteArrayOutputStream()
        while (true) {
            val byte = input.byteAt(position)
            if (byte < 0 || PdfSyntax.isWhiteSpace(byte) || PdfSyntax.isDelimiter(byte)) {
                break
            }
            bytes.write(byte)
            position++
            checkLength(bytes.size(), start)
        }
        val value = bytes.toByteArray()
        val kind = if (PdfSyntax.isNumber(value)) PdfTokenKind.Number else PdfTokenKind.Keyword
        return PdfToken(kind, value, start)
    }

    // `#xx` stands for one byte; a `#` without two hex digits after it is kept as it is, as readers do.
    private fun readName(start: Long): PdfToken {
        position++
        val raw = ByteArrayOutputStream()
        val decoded = ByteArrayOutputStream()
        while (true) {
            val byte = input.byteAt(position)
            if (byte < 0 || PdfSyntax.isWhiteSpace(byte) || PdfSyntax.isDelimiter(byte)) {
                break
            }
            raw.write(byte)
            position++
            val high = PdfSyntax.hexValue(input.byteAt(position))
            val low = PdfSyntax.hexValue(input.byteAt(position + 1))
            if (byte == '#'.code && high >= 0 && low >= 0) {
                raw.write(input.byteAt(position))
                raw.write(input.byteAt(position + 1))
                decoded.write(high * 16 + low)
                position += 2
            } else {
                decoded.write(byte)
            }
            checkLength(raw.size(), start)
        }
        return PdfToken(PdfTokenKind.Name, decoded.toByteArray(), start, raw.toByteArray())
    }

    private fun readLiteralString(start: Long): PdfToken {
        position++
        val bytes = ByteArrayOutputStream()
        var depth = 1
        while (true) {
            val byte = input.byteAt(position)
            if (byte < 0) {
                throw MalformedFileException("String at $start isn't closed")
            }
            position++
            when (byte) {
                '\\'.code -> readEscape(bytes)
                '('.code -> {
                    depth++
                    bytes.write(byte)
                }
                ')'.code -> {
                    depth--
                    if (depth == 0) {
                        return PdfToken(PdfTokenKind.LiteralString, bytes.toByteArray(), start)
                    }
                    bytes.write(byte)
                }
                // An end of line inside a string is read as a single line feed, whatever the file used.
                CARRIAGE_RETURN -> {
                    if (input.byteAt(position) == LINE_FEED) {
                        position++
                    }
                    bytes.write(LINE_FEED)
                }
                else -> bytes.write(byte)
            }
            checkLength(bytes.size(), start)
        }
    }

    private fun readEscape(bytes: ByteArrayOutputStream) {
        val byte = input.byteAt(position)
        if (byte < 0) {
            return
        }
        position++
        when (byte.toChar()) {
            'n' -> bytes.write(LINE_FEED)
            'r' -> bytes.write(CARRIAGE_RETURN)
            't' -> bytes.write(0x09)
            'b' -> bytes.write(BACKSPACE)
            'f' -> bytes.write(FORM_FEED)
            // A backslash before an end of line continues the string on the next line.
            '\r' -> if (input.byteAt(position) == LINE_FEED) {
                position++
            }
            '\n' -> Unit
            in '0'..'7' -> {
                // Up to three octal digits.
                var value = byte - '0'.code
                var digits = 1
                while (digits < 3 && input.byteAt(position) in '0'.code..'7'.code) {
                    value = value * 8 + (input.byteAt(position) - '0'.code)
                    position++
                    digits++
                }
                bytes.write(value and 0xFF)
            }
            // `\(`, `\)`, `\\`, and any other character, which stands for itself.
            else -> bytes.write(byte)
        }
    }

    // White space between digits is ignored, and an odd last digit is followed by an implied 0.
    private fun readHexString(start: Long): PdfToken {
        position++
        val bytes = ByteArrayOutputStream()
        var high = -1
        while (true) {
            val byte = input.byteAt(position)
            if (byte < 0) {
                throw MalformedFileException("Hex string at $start isn't closed")
            }
            position++
            if (byte == '>'.code) {
                break
            }
            if (PdfSyntax.isWhiteSpace(byte)) {
                continue
            }
            val digit = PdfSyntax.hexValue(byte)
            if (digit < 0) {
                throw MalformedFileException("Hex string at $start has a non-hex character")
            }
            if (high < 0) {
                high = digit
            } else {
                bytes.write(high * 16 + digit)
                high = -1
            }
            checkLength(bytes.size(), start)
        }
        if (high >= 0) {
            bytes.write(high * 16)
        }
        return PdfToken(PdfTokenKind.HexString, bytes.toByteArray(), start)
    }

    private fun checkLength(length: Int,
                            start: Long) {
        if (length > MAX_TOKEN_LENGTH) {
            throw MalformedFileException("Token at $start is longer than $MAX_TOKEN_LENGTH bytes")
        }
    }

    // endregion Methods
}
