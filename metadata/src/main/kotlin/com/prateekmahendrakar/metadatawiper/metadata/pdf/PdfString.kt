package com.prateekmahendrakar.metadatawiper.metadata.pdf

// The decoded bytes, and whether the file wrote them as `<hex>` rather than `(literal)`.
class PdfString(val bytes: ByteArray,
                val isHex: Boolean) : PdfObject {

    // region Methods

    override fun equals(other: Any?): Boolean {
        return other is PdfString && other.isHex == isHex && other.bytes.contentEquals(bytes)
    }

    override fun hashCode(): Int = bytes.contentHashCode() * 31 + isHex.hashCode()

    override fun toString(): String = "PdfString(${bytes.size} bytes)"

    // endregion Methods
}
