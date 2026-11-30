package com.prateekmahendrakar.metadatawiper.metadata.pdf

// Entries in file order. A key the file repeats keeps its last value, as readers do.
data class PdfDictionary(val entries: Map<PdfName, PdfObject>) : PdfObject {

    // region Methods

    operator fun get(key: String): PdfObject? = entries[PdfName.of(key)]

    fun containsKey(key: String): Boolean = entries.containsKey(PdfName.of(key))

    // The value of a name entry such as /Type, or null when it's missing or not a name.
    fun nameOf(key: String): String? = (get(key) as? PdfName)?.value

    // endregion Methods
}
