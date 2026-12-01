package com.prateekmahendrakar.metadatawiper.metadata.flac

import com.prateekmahendrakar.metadatawiper.metadata.MetadataItem
import com.prateekmahendrakar.metadatawiper.metadata.MetadataWarning
import com.prateekmahendrakar.metadatawiper.metadata.io.Splice

// What a FLAC file holds, and the splices that cut or rewrite it (sorted).
class FlacStripPlan(val items: List<MetadataItem>,
                    val warnings: List<MetadataWarning>,
                    val splices: List<Splice>)
