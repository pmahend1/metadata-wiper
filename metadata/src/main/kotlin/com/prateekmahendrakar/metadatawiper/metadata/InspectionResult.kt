package com.prateekmahendrakar.metadatawiper.metadata

// pageCount is set for documents only: the app shows it, and the cleaned copy must have as many pages.
data class InspectionResult(val format: FileFormat,
                            val items: List<MetadataItem>,
                            val warnings: List<MetadataWarning> = emptyList(),
                            val pageCount: Int? = null)
