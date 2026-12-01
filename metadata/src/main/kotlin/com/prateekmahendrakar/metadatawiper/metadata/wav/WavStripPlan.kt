package com.prateekmahendrakar.metadatawiper.metadata.wav

import com.prateekmahendrakar.metadatawiper.metadata.MetadataItem
import com.prateekmahendrakar.metadatawiper.metadata.MetadataWarning
import com.prateekmahendrakar.metadatawiper.metadata.io.Splice

// What a WAV file holds, and the splices that cut or rewrite it (sorted).
class WavStripPlan(val items: List<MetadataItem>,
                   val warnings: List<MetadataWarning>,
                   val splices: List<Splice>)
