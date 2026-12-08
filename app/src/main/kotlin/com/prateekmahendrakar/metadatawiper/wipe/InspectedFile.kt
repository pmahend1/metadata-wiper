package com.prateekmahendrakar.metadatawiper.wipe

// localCopy is null when the source could be read in place; otherwise the caller owns it and deletes it.
data class InspectedFile(val file: SelectedFile,
                         val localCopy: LocalCopy?)
