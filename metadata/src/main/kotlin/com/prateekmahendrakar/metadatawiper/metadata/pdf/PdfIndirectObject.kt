package com.prateekmahendrakar.metadatawiper.metadata.pdf

// `number generation obj … endobj` as found at [offset].
data class PdfIndirectObject(val number: Int,
                             val generation: Int,
                             val value: PdfObject,
                             val offset: Long)
