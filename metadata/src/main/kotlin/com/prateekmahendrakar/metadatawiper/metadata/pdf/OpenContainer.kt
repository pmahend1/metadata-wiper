package com.prateekmahendrakar.metadatawiper.metadata.pdf

// An array or dictionary the parser has started but not yet closed.
class OpenContainer(val isDictionary: Boolean,
                    val start: Long) {

    // region State

    val items = mutableListOf<PdfObject>()

    // endregion State
}
