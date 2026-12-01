package com.prateekmahendrakar.metadatawiper.metadata.pdf

// Markup annotations (ISO 32000-2 §12.5.6.2) carry an author in /T; on a widget, /T is the form field's name.
object PdfAnnotations {

    // region State

    private val markupSubtypes = setOf("Text", "FreeText", "Line", "Square", "Circle", "Polygon", "PolyLine",
                                       "Highlight", "Underline", "Squiggly", "StrikeOut", "Stamp", "Caret", "Ink",
                                       "Sound", "Redact", "FileAttachment")

    // endregion State

    // region Methods

    fun isMarkup(dictionary: PdfDictionary): Boolean {
        val type = dictionary.nameOf("Type")
        return (type == null || type == "Annot") && dictionary.nameOf("Subtype") in markupSubtypes
    }

    // endregion Methods
}
