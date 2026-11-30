package com.prateekmahendrakar.metadatawiper.metadata.pdf

// The merged `/Prev` chain: the newest entry for each object, the newest value of each trailer key, and how many sections there were.
data class PdfCrossReference(val entries: Map<Int, PdfXrefEntry>,
                             val trailer: PdfDictionary,
                             val sectionCount: Int)
