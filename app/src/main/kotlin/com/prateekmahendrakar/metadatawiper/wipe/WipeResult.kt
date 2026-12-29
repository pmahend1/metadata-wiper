package com.prateekmahendrakar.metadatawiper.wipe

// Implementations: CleanedResult, NothingToRemoveResult, UnsupportedResult, FailedResult.
sealed interface WipeResult {

    // region State

    // True when the file may still hold metadata, or wasn't checked in full.
    val hasWarnings: Boolean
        get() = false

    // endregion State
}
