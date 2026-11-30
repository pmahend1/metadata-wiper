package com.prateekmahendrakar.metadatawiper.metadata.audiotag

import com.prateekmahendrakar.metadatawiper.metadata.MetadataItem
import com.prateekmahendrakar.metadatawiper.metadata.MetadataWarning
import com.prateekmahendrakar.metadatawiper.metadata.io.Splice

// What the tags around an audio stream hold, and the splices that cut or rewrite them (sorted).
data class AudioTagPlan(val items: List<MetadataItem>,
                        val warnings: List<MetadataWarning>,
                        val splices: List<Splice>)
