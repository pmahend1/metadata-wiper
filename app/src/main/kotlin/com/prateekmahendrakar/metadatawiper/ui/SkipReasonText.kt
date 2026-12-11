package com.prateekmahendrakar.metadatawiper.ui

import androidx.annotation.PluralsRes
import androidx.compose.runtime.Composable
import androidx.compose.ui.res.pluralStringResource
import androidx.compose.ui.res.stringResource
import com.prateekmahendrakar.metadatawiper.R
import com.prateekmahendrakar.metadatawiper.metadata.UnsupportedReason
import com.prateekmahendrakar.metadatawiper.wipe.SkipReason
import com.prateekmahendrakar.metadatawiper.wipe.WipeFailure

// "1 encrypted file, 2 damaged files"; past maxGroups, the files of the remaining groups are counted as "and N more".
@Composable
fun skipReasonsText(counts: Map<SkipReason, Int>,
                    maxGroups: Int = Int.MAX_VALUE): String {
    val shown = counts.entries.take(maxGroups)
    val groups = shown.map { [reason, count] -> pluralStringResource(id = pluralOf(reason), count = count, count) }
                      .joinToString(", ")
    val remaining = counts.values.sum() - shown.sumOf { it.value }
    if (remaining == 0) {
        return groups
    }
    return stringResource(id = R.string.skip_reasons_more, groups, remaining)
}

@PluralsRes
internal fun pluralOf(reason: SkipReason): Int {
    return when (reason) {
        SkipReason.Damaged -> R.plurals.skip_damaged
        is SkipReason.Unsupported -> when (reason.reason) {
            UnsupportedReason.UnknownFormat -> R.plurals.skip_unknown_format
            UnsupportedReason.NotYetSupported -> R.plurals.skip_not_yet_supported
            UnsupportedReason.InStreamMetadata -> R.plurals.skip_in_stream
            UnsupportedReason.Encrypted -> R.plurals.skip_encrypted
            UnsupportedReason.ExternalReferences -> R.plurals.skip_external_references
            UnsupportedReason.Signed -> R.plurals.skip_signed
        }
        is SkipReason.Failed -> when (reason.failure) {
            WipeFailure.Unreadable -> R.plurals.skip_unreadable
            WipeFailure.Malformed -> R.plurals.skip_damaged
            WipeFailure.MetadataRemained -> R.plurals.skip_metadata_remained
            WipeFailure.InvalidOutput -> R.plurals.skip_invalid_output
            WipeFailure.DecodeFailed -> R.plurals.skip_decode_failed
            WipeFailure.WriteFailed -> R.plurals.skip_write_failed
            WipeFailure.InsufficientSpace -> R.plurals.skip_insufficient_space
            WipeFailure.Canceled -> R.plurals.skip_canceled
            WipeFailure.Unexpected -> R.plurals.skip_unexpected
        }
    }
}
