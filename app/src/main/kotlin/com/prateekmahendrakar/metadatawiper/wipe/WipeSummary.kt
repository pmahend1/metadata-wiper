package com.prateekmahendrakar.metadatawiper.wipe

data class WipeSummary(val cleaned: Int,
                       val nothingToRemove: Int,
                       val unsupported: Int,
                       val failed: Int,
                       val unchangedWithWarnings: Int = 0,
                       val skipReasons: Map<SkipReason, Int> = emptyMap()) {

    // region State

    // A file with warnings may still hold metadata, so it's never counted as clean.
    val alreadyClean: Int
        get() = nothingToRemove - unchangedWithWarnings

    val skipped: Int
        get() = unsupported + failed

    val isCompleteSuccess: Boolean
        get() = cleaned > 0 && nothingToRemove == 0 && skipped == 0

    // endregion State

    companion object {

        // region Methods

        fun of(results: List<WipeResult>): WipeSummary {
            return WipeSummary(cleaned = results.count { it is CleanedResult },
                               nothingToRemove = results.count { it is NothingToRemoveResult },
                               unsupported = results.count { it is UnsupportedResult },
                               failed = results.count { it is FailedResult },
                               unchangedWithWarnings = results.count { it is NothingToRemoveResult && it.hasWarnings },
                               skipReasons = SkipReason.counts(results.mapNotNull { SkipReason.of(it) }))
        }

        // endregion Methods
    }
}
