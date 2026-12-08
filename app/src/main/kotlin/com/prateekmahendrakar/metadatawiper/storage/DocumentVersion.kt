package com.prateekmahendrakar.metadatawiper.storage

// What a provider reports about a document's content, to tell whether it changed since it was read.
data class DocumentVersion(val size: Long?,
                           val lastModified: Long?) {

    // region State

    val isKnown: Boolean
        get() = size != null || lastModified != null

    // endregion State
}
