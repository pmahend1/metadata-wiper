package com.prateekmahendrakar.metadatawiper.metadata.pdf

import com.prateekmahendrakar.metadatawiper.metadata.io.FileSpan

// [data] is where the stream's bytes lie in the file; they're copied or decoded from there, never held.
data class PdfStream(val dictionary: PdfDictionary,
                     val data: FileSpan) : PdfObject
