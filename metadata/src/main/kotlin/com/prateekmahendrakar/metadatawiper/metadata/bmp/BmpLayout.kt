package com.prateekmahendrakar.metadatawiper.metadata.bmp

import com.prateekmahendrakar.metadatawiper.metadata.io.FileSpan

// [profile] is null unless a V5 header points at one. [trailing] is null when nothing but zeros follows the pixels and the profile.
data class BmpLayout(val profile: BmpProfile?,
                     val trailing: FileSpan?)
