package com.prateekmahendrakar.metadatawiper.metadata.pdf

// Kept as the file wrote it, so rewriting a real like `.5` or `-0` doesn't change its text.
data class PdfNumber(val text: String) : PdfObject {

    // region State

    val isInteger: Boolean
        get() = text.contains('.') == false

    // endregion State

    // region Methods

    // Null for reals and for integers too large for a Long.
    fun toLongOrNull(): Long? = if (isInteger) text.toLongOrNull() else null

    fun toDouble(): Double = text.toDoubleOrNull() ?: 0.0

    // endregion Methods
}
