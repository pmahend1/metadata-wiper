package com.prateekmahendrakar.metadatawiper.metadata.movie

import com.prateekmahendrakar.metadatawiper.metadata.isobmff.Box

// A `meta` box's iTunes item list: [childrenStart] follows the `meta` header, which differs between ISO and QuickTime.
data class ItemList(val childrenStart: Long,
                    val handler: Box,
                    val list: Box)
