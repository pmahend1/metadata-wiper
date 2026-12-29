package com.prateekmahendrakar.metadatawiper.wipe

import com.prateekmahendrakar.metadatawiper.metadata.UnsupportedReason

// Why a file can't be or wasn't cleaned, grouped so a summary can say "1 encrypted file, 2 damaged files".
sealed interface SkipReason {

    data class Unsupported(val reason: UnsupportedReason) : SkipReason

    data class Failed(val failure: WipeFailure) : SkipReason

    // A selected file with no unsupported reason didn't parse, which is what a Malformed failure means too.
    data object Damaged : SkipReason

    companion object {

        // region Methods

        fun of(unsupportedReason: UnsupportedReason?): SkipReason = unsupportedReason?.let(::Unsupported) ?: Damaged

        fun of(result: WipeResult): SkipReason? {
            return when (result) {
                is UnsupportedResult -> Unsupported(result.reason)
                is FailedResult -> if (result.failure == WipeFailure.Malformed) Damaged else Failed(result.failure)
                is CleanedResult, is NothingToRemoveResult -> null
            }
        }

        // Largest group first; groups of the same size keep the order their first file came in.
        fun counts(reasons: List<SkipReason>): Map<SkipReason, Int> {
            return reasons.groupingBy { it }
                          .eachCount()
                          .entries
                          .sortedByDescending { it.value }
                          .associate { it.key to it.value }
        }

        // endregion Methods
    }
}
