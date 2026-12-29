package com.prateekmahendrakar.metadatawiper.metadata.pdf

import com.prateekmahendrakar.metadatawiper.metadata.MetadataItem
import com.prateekmahendrakar.metadatawiper.metadata.MetadataWarning

/*
 * What PdfMetadataReader found, plus what the app needs beyond the items: the page count
 * (the cleaned file must have as many), whether the cross-reference had to be rebuilt, and
 * how many images can hold metadata that wasn't checked, which [warnings] leaves out.
 */
data class PdfInspection(val items: List<MetadataItem>,
                         val warnings: List<MetadataWarning>,
                         val pageCount: Int,
                         val revisionCount: Int,
                         val reconstructed: Boolean,
                         val uncheckedImageCount: Int)
