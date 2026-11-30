package com.prateekmahendrakar.metadatawiper.metadata.pdf

/*
 * A name with its `#xx` escapes decoded into [value] (bytes as ISO-8859-1 characters), and
 * [raw] as the file wrote it after the slash. Two names are equal when their values are, so
 * `/Type` and `/T#79pe` are the same key.
 */
class PdfName(val value: String,
              val raw: ByteArray) : PdfObject {

    // region Methods

    override fun equals(other: Any?): Boolean = other is PdfName && other.value == value

    override fun hashCode(): Int = value.hashCode()

    override fun toString(): String = "/$value"

    companion object {
        fun of(value: String): PdfName = PdfName(value, value.toByteArray(Charsets.ISO_8859_1))
    }

    // endregion Methods
}
