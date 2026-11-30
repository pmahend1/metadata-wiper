package com.prateekmahendrakar.metadatawiper.metadata.pdf

// Character classes from ISO 32000-2 §7.2.3.
object PdfSyntax {

    // region State

    private val whiteSpace = setOf(0x00, 0x09, 0x0A, 0x0C, 0x0D, 0x20)
    private val delimiters = "()<>[]{}/%".map { it.code }.toSet()

    // endregion State

    // region Methods

    fun isWhiteSpace(byte: Int): Boolean = byte in whiteSpace

    fun isDelimiter(byte: Int): Boolean = byte in delimiters

    fun isEndOfLine(byte: Int): Boolean = byte == 0x0A || byte == 0x0D

    fun isDigit(byte: Int): Boolean = byte in '0'.code..'9'.code

    // -1 for a byte that isn't a hex digit.
    fun hexValue(byte: Int): Int {
        return when (byte) {
            in '0'.code..'9'.code -> byte - '0'.code
            in 'a'.code..'f'.code -> byte - 'a'.code + 10
            in 'A'.code..'F'.code -> byte - 'A'.code + 10
            else -> -1
        }
    }

    // An optional sign, digits and at most one point, with at least one digit: `12`, `-3`, `.5`, `4.`.
    fun isNumber(token: ByteArray): Boolean {
        var index = 0
        if (token.isNotEmpty() && (token[0] == '+'.code.toByte() || token[0] == '-'.code.toByte())) {
            index++
        }
        var digits = 0
        var points = 0
        while (index < token.size) {
            val byte = token[index].toInt()
            when {
                isDigit(byte) -> digits++
                byte == '.'.code -> points++
                else -> return false
            }
            index++
        }
        return digits > 0 && points <= 1
    }

    // endregion Methods
}
