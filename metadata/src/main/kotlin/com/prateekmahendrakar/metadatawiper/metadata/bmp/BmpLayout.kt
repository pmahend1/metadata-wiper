package com.prateekmahendrakar.metadatawiper.metadata.bmp

import com.prateekmahendrakar.metadatawiper.metadata.io.FileSpan

/*
 * [profile] is null unless a V5 header points at one. [gaps] are between the headers, pixels and
 * profile, where nothing points, and leave out any that are all zeros. [trailing] is null when
 * nothing but zeros follows the pixels and the profile.
 */
data class BmpLayout(val profile: BmpProfile?,
                     val gaps: List<FileSpan>,
                     val trailing: FileSpan?)
