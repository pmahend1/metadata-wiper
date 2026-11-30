package com.prateekmahendrakar.metadatawiper.metadata.matroska

import com.prateekmahendrakar.metadatawiper.metadata.MetadataItem
import com.prateekmahendrakar.metadatawiper.metadata.io.BlankedRange

// A cover attachment that can be kept: what it holds, and the bytes that rewrite it in place with its picture cleaned.
data class KeptCover(val items: List<MetadataItem>,
                     val rewrite: BlankedRange)
