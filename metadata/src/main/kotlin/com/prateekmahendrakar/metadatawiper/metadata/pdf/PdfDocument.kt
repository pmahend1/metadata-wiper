package com.prateekmahendrakar.metadatawiper.metadata.pdf

import com.prateekmahendrakar.metadatawiper.metadata.io.FileSpan

/*
 * A parsed PDF: the merged trailer and a resolver for everything it reaches. [revisionCount]
 * is how many times the file was saved (incremental updates leave earlier versions behind);
 * [trailingData] is anything after the last `%%EOF` that isn't white space. [startXref] is
 * where the newest cross-reference section starts, or null when it had to be rebuilt.
 */
class PdfDocument(val input: PdfInput,
                  val version: String,
                  val headerOffset: Long,
                  val trailer: PdfDictionary,
                  val resolver: PdfObjectResolver,
                  val revisionCount: Int,
                  private val xrefReconstructed: Boolean,
                  val trailingData: FileSpan?,
                  val startXref: Long?) {

    // region State

    // The cross-reference was unusable and rebuilt by scanning, or pointed at the wrong place for some objects.
    val reconstructed: Boolean
        get() = xrefReconstructed || resolver.repaired

    // endregion State

    // region Methods

    fun resolve(value: PdfObject?): PdfObject? = resolver.resolve(value)

    fun dictionary(value: PdfObject?): PdfDictionary? {
        return when (val resolved = resolve(value)) {
            is PdfDictionary -> resolved
            is PdfStream -> resolved.dictionary
            else -> null
        }
    }

    // endregion Methods
}
