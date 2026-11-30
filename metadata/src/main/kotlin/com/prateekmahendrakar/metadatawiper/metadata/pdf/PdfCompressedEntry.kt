package com.prateekmahendrakar.metadatawiper.metadata.pdf

// The [index]th object inside the object stream numbered [streamNumber].
data class PdfCompressedEntry(val streamNumber: Int,
                              val index: Int) : PdfXrefEntry
