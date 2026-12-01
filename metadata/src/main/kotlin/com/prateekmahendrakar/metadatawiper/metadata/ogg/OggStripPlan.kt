package com.prateekmahendrakar.metadatawiper.metadata.ogg

import com.prateekmahendrakar.metadatawiper.metadata.MetadataItem
import com.prateekmahendrakar.metadatawiper.metadata.MetadataWarning

// What an Ogg file holds, and how each link is rewritten. Nothing after [audioEnd] is written.
class OggStripPlan(val items: List<MetadataItem>,
                   val warnings: List<MetadataWarning>,
                   val links: List<OggLinkPlan>,
                   val audioEnd: Long)
