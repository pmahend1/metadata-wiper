package com.prateekmahendrakar.metadatawiper.metadata.pdf

data class PdfInUseEntry(val offset: Long,
                         val generation: Int) : PdfXrefEntry
