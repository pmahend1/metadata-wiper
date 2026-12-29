package com.prateekmahendrakar.metadatawiper.metadata.pdf

class PdfImageClassifier(private val document: PdfDocument) {

    // region State

    private companion object {
        private val dctFilters = setOf(listOf("DCTDecode"), listOf("DCT"))
        private val imageFilters = setOf("DCTDecode", "DCT", "JPXDecode")

        // The JPEG 2000 signature box. A bare codestream has no boxes, so nowhere to keep metadata.
        private val jp2Signature = byteArrayOf(0, 0, 0, 0x0C, 0x6A, 0x50, 0x20, 0x20, 0x0D, 0x0A, 0x87.toByte(), 0x0A)
    }

    // endregion State

    // region Methods

    fun kindOf(stream: PdfStream): PdfImageKind {
        if ((document.resolve(stream.dictionary["Subtype"]) as? PdfName)?.value != "Image") {
            return PdfImageKind.NotAnImage
        }
        val filters = filtersOf(stream.dictionary)
        return when {
            filters in dctFilters -> PdfImageKind.Jpeg
            filters == listOf("JPXDecode") -> if (startsWithJp2Signature(stream)) PdfImageKind.Unchecked else PdfImageKind.WithoutMetadata
            filters.any { it in imageFilters } -> PdfImageKind.Unchecked
            else -> PdfImageKind.WithoutMetadata
        }
    }

    private fun startsWithJp2Signature(stream: PdfStream): Boolean {
        return stream.data.length >= jp2Signature.size &&
               document.input.readBytes(stream.data.start, jp2Signature.size).contentEquals(jp2Signature)
    }

    private fun filtersOf(dictionary: PdfDictionary): List<String> {
        return when (val filter = document.resolve(dictionary["Filter"])) {
            is PdfName -> listOf(filter.value)
            is PdfArray -> filter.items.mapNotNull { (document.resolve(it) as? PdfName)?.value }
            else -> emptyList()
        }
    }

    // endregion Methods
}
