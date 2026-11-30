package com.prateekmahendrakar.metadatawiper.metadata.pdf

import com.prateekmahendrakar.metadatawiper.metadata.MetadataItem

/*
 * What PdfMetadataReader found, plus what the app needs beyond the items: the page count
 * (the cleaned file must have as many), whether the cross-reference had to be rebuilt, and
 * how many DCT images couldn't be parsed as JPEGs, so their EXIF wasn't checked.
 */
data class PdfInspection(val items: List<MetadataItem>,
                         val pageCount: Int,
                         val revisionCount: Int,
                         val reconstructed: Boolean,
                         val uncheckedImageCount: Int)
