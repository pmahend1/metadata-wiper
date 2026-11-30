package com.prateekmahendrakar.metadatawiper.metadata.pdf

/*
 * [bytes] is the decoded value: a string's bytes, a name's bytes after `#xx` decoding, a
 * keyword's or number's characters. [raw] is a name as written after the slash; for other
 * kinds it's the same as [bytes].
 */
class PdfToken(val kind: PdfTokenKind,
               val bytes: ByteArray,
               val start: Long,
               val raw: ByteArray = bytes) {

    // region State

    val text: String
        get() = String(bytes, Charsets.ISO_8859_1)

    // endregion State

    // region Methods

    fun isKeyword(keyword: String): Boolean = kind == PdfTokenKind.Keyword && text == keyword

    // A non-negative integer with no sign, as object numbers and generations are written.
    fun asUnsignedInteger(): Long? {
        if (kind != PdfTokenKind.Number || bytes.isEmpty() || bytes.size > 19) {
            return null
        }
        if (bytes.all { it in '0'.code.toByte()..'9'.code.toByte() } == false) {
            return null
        }
        return text.toLongOrNull()
    }

    // endregion Methods
}
