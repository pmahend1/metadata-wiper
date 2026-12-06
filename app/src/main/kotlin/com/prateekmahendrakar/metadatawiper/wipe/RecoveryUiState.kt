package com.prateekmahendrakar.metadatawiper.wipe

import com.prateekmahendrakar.metadatawiper.storage.PendingWrite

/* Kept apart from WipeUiState, whose selection is reset on every pick and clear, because these
   outlive any selection. unfinishedReplaces hold a cleaned copy until the user saves or discards it. */
data class RecoveryUiState(val progress: RecoveryProgress? = null,
                           val notices: List<RecoveryNotice> = emptyList(),
                           val unfinishedReplaces: List<PendingWrite> = emptyList()) {

    // region State

    val hasContent: Boolean
        get() = progress != null || notices.isNotEmpty() || unfinishedReplaces.isNotEmpty()

    // endregion State
}
