package com.prateekmahendrakar.metadatawiper.ui

import androidx.annotation.StringRes
import com.prateekmahendrakar.metadatawiper.R
import com.prateekmahendrakar.metadatawiper.wipe.CleanedResult
import com.prateekmahendrakar.metadatawiper.wipe.FailedResult
import com.prateekmahendrakar.metadatawiper.wipe.NothingToRemoveResult
import com.prateekmahendrakar.metadatawiper.wipe.UnsupportedResult
import com.prateekmahendrakar.metadatawiper.wipe.WipeFailure
import com.prateekmahendrakar.metadatawiper.wipe.WipeResult

object WipeResultText {

    // region Methods

    @StringRes
    fun status(result: WipeResult): Int {
        return when (result) {
            is CleanedResult -> R.string.status_cleaned
            is NothingToRemoveResult -> R.string.status_nothing_to_remove
            is UnsupportedResult -> R.string.status_unsupported
            is FailedResult -> if (result.failure == WipeFailure.Canceled) R.string.status_canceled else R.string.status_failed
        }
    }

    // Only the InsufficientSpace string uses its argument, the size needed.
    @StringRes
    fun failure(failure: WipeFailure): Int {
        return when (failure) {
            WipeFailure.Unreadable -> R.string.failure_unreadable
            WipeFailure.Malformed -> R.string.failure_malformed
            WipeFailure.MetadataRemained -> R.string.failure_metadata_remained
            WipeFailure.InvalidOutput -> R.string.failure_invalid_output
            WipeFailure.DecodeFailed -> R.string.failure_decode_failed
            WipeFailure.WriteFailed -> R.string.failure_write_failed
            WipeFailure.InsufficientSpace -> R.string.failure_insufficient_space
            WipeFailure.Canceled -> R.string.failure_canceled
            WipeFailure.Unexpected -> R.string.failure_unexpected
        }
    }

    // endregion Methods
}
