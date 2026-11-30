package com.prateekmahendrakar.metadatawiper.metadata.pdf

// A start tag as XmpSummaryReader scanned it; [end] is the offset just after its `>`.
class XmpTag(val name: String,
             val attributes: List<Pair<String, String>>,
             val selfClosing: Boolean,
             val end: Int)
