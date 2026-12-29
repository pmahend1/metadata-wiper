package com.prateekmahendrakar.metadatawiper.wipe

import com.prateekmahendrakar.metadatawiper.metadata.MetadataWarning

// Warnings mean the file isn't known to be clean: something in it was kept or couldn't be checked.
data class NothingToRemoveResult(val warnings: List<MetadataWarning> = emptyList()) : WipeResult {

    // region State

    override val hasWarnings: Boolean
        get() = warnings.isNotEmpty()

    // endregion State
}
