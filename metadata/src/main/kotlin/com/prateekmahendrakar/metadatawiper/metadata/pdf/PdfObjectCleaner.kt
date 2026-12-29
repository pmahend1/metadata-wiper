package com.prateekmahendrakar.metadatawiper.metadata.pdf

/*
 * What a cleaned PDF keeps of each object, as ISO 32000-2 lays the keys out (plans §3.2).
 * The planner and the writer both run every object through it, so the references the planner
 * numbers are exactly the ones the writer writes. Removing a key is enough to drop what it
 * points to: an object only reachable through it is never numbered, so never written.
 */
class PdfObjectCleaner(private val catalogNumber: Int,
                       private val addsMinimalXmp: Boolean) {

    // region State

    companion object {
        // Stands for the minimal PDF/A XMP the writer adds. No object in a file has a negative number.
        val MINIMAL_XMP = PdfReference(-1, 0)

        /*
         * XMP, Illustrator and Photoshop private data, page thumbnails, dates (attachments' /Params,
         * comments), the addresses and times of captured web pages, and the app that made a layer.
         */
        private val removedKeys = setOf("Metadata", "PieceInfo", "LastModified", "Thumb", "CreationDate", "ModDate", "SpiderInfo",
                                        "CreatorInfo").map(PdfName::of).toSet()

        // A comment's author, modification date and name; its text stays.
        private val markupKeys = setOf("T", "M", "NM").map(PdfName::of).toSet()

        // The writer gives every stream a fresh /Length.
        private val length = PdfName.of("Length")
        private val metadata = PdfName.of("Metadata")

        // Usage rights (UR3), an Adobe signature a rewrite invalidates.
        private val permissions = PdfName.of("Perms")
    }

    // endregion State

    // region Methods

    // [number] is the object's number in the input.
    fun clean(number: Int,
              value: PdfObject): PdfObject {
        val cleaned = cleanValue(value)
        if (number != catalogNumber || cleaned !is PdfDictionary) {
            return cleaned
        }
        val entries = LinkedHashMap(cleaned.entries)
        entries.remove(permissions)
        if (addsMinimalXmp) {
            entries[metadata] = MINIMAL_XMP
        }
        return PdfDictionary(entries)
    }

    // Nesting is bounded by the parser's MAX_DEPTH, so this recursion is too.
    private fun cleanValue(value: PdfObject): PdfObject {
        return when (value) {
            is PdfStream -> PdfStream(cleanDictionary(value.dictionary, isStream = true), value.data)
            is PdfDictionary -> cleanDictionary(value, isStream = false)
            is PdfArray -> PdfArray(value.items.map(::cleanValue))
            else -> value
        }
    }

    private fun cleanDictionary(dictionary: PdfDictionary,
                                isStream: Boolean): PdfDictionary {
        val isMarkup = PdfAnnotations.isMarkup(dictionary)
        val entries = LinkedHashMap<PdfName, PdfObject>()
        for ((key, value) in dictionary.entries) {
            val removed = key in removedKeys || (isMarkup && key in markupKeys) || (isStream && key == length)
            if (removed == false) {
                entries[key] = cleanValue(value)
            }
        }
        return PdfDictionary(entries)
    }

    // endregion Methods
}
