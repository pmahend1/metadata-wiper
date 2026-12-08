package com.prateekmahendrakar.metadatawiper.wipe

import com.prateekmahendrakar.metadatawiper.metadata.StripOptions
import com.prateekmahendrakar.metadatawiper.share.PendingShare

// canOverwrite is false for files shared in from another app, which usually grant read access only.
data class WipeUiState(val files: List<SelectedFile> = emptyList(),
                       val canOverwrite: Boolean = true,
                       val isBusy: Boolean = false,
                       val progress: WipeProgress? = null,
                       val loading: LoadingProgress? = null,
                       val isCanceling: Boolean = false,
                       val freeSpace: Long = Long.MAX_VALUE,
                       val results: List<FileWipeResult> = emptyList(),
                       val lastAction: WipeAction? = null,
                       val pendingShare: PendingShare? = null) {

    // region State

    val uncleanableCount: Int
        get() = files.count { it.canBeCleaned == false }

    val skipReasons: Map<SkipReason, Int>
        get() = SkipReason.counts(files.filter { it.canBeCleaned == false }.map { SkipReason.of(it.unsupportedReason) })

    val spaceToShare: Long
        get() = WipeSpace.neededToShare(files.filter { it.canBeCleaned }.map { it.maxOutputSize })

    val summary: WipeSummary
        get() = WipeSummary.of(results.map { it.result })

    // Google Photos backs up images and video, so it may already hold the original of one just replaced.
    val showsBackupTip: Boolean
        get() = lastAction == WipeAction.Replaced && results.any { it.result is CleanedResult && it.file.isPhotoOrVideo }

    // Files with nothing to remove are shared as they are, so they count as shareable too.
    val shareableResults: List<FileWipeResult>
        get() = results.filter { it.result is CleanedResult || it.result is NothingToRemoveResult }

    val hasShareableResults: Boolean
        get() = shareableResults.isNotEmpty()

    // Files a later action may read again: those still selected, and those the results can share again.
    val fileIdsInUse: Set<Long>
        get() = (files + shareableResults.map { it.file }).map { it.id }.toSet()

    // endregion State

    // region Methods

    fun withoutFile(id: Long): WipeUiState = copy(files = files.filter { it.id != id })

    fun hasRemovableMetadata(options: StripOptions): Boolean = files.any { it.hasRemovableMetadata(options) }

    fun fileCount(action: WipeAction,
                  options: StripOptions): Int = files.count { action.writes(it.canBeCleaned, it.hasRemovableMetadata(options)) }

    fun spaceToSave(options: StripOptions): Long {
        return WipeSpace.neededToSave(files.filter { it.hasRemovableMetadata(options) }.map { it.maxOutputSize })
    }

    // endregion Methods
}
