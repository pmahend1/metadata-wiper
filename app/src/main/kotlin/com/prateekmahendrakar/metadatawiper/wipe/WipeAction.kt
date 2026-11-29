package com.prateekmahendrakar.metadatawiper.wipe

enum class WipeAction {
    Saved,
    Replaced,
    Shared;

    // region Methods

    // Sharing needs every file, so one with nothing to remove is shared as it is; saving skips it.
    fun writes(canBeCleaned: Boolean,
               hasRemovableMetadata: Boolean): Boolean {
        return when (this) {
            Saved, Replaced -> hasRemovableMetadata
            Shared -> canBeCleaned
        }
    }

    // endregion Methods
}
