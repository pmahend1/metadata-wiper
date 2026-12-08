package com.prateekmahendrakar.metadatawiper.wipe

import com.prateekmahendrakar.metadatawiper.metadata.FileFormat
import com.prateekmahendrakar.metadatawiper.metadata.StripReport
import com.prateekmahendrakar.metadatawiper.metadata.UnsupportedReason
import org.junit.Assert.assertEquals
import org.junit.Test

class WipeSummaryTest {

    // region Methods

    @Test
    fun countsEachOutcome() {
        val results = listOf(CleanedResult(StripReport(emptyList(), emptyList(), emptyList())),
                             CleanedResult(StripReport(emptyList(), emptyList(), emptyList())),
                             NothingToRemoveResult,
                             UnsupportedResult(FileFormat.Png, UnsupportedReason.NotYetSupported),
                             FailedResult(WipeFailure.WriteFailed))
        val summary = WipeSummary.of(results)
        assertEquals(listOf(2, 1, 1, 1, 2), listOf(summary.cleaned, summary.nothingToRemove, summary.unsupported, summary.failed, summary.skipped))
    }

    @Test
    fun groupsSkippedFilesByReason() {
        val results = listOf(CleanedResult(StripReport(emptyList(), emptyList(), emptyList())),
                             UnsupportedResult(FileFormat.Pdf, UnsupportedReason.Encrypted),
                             FailedResult(WipeFailure.Malformed),
                             UnsupportedResult(FileFormat.Pdf, UnsupportedReason.Encrypted),
                             FailedResult(WipeFailure.Canceled))
        assertEquals(mapOf(SkipReason.Unsupported(UnsupportedReason.Encrypted) to 2,
                           SkipReason.Damaged to 1,
                           SkipReason.Failed(WipeFailure.Canceled) to 1),
                     WipeSummary.of(results).skipReasons)
    }

    @Test
    fun isCompleteSuccessOnlyWhenEveryFileWasCleaned() {
        val cleaned = CleanedResult(StripReport(emptyList(), emptyList(), emptyList()))
        assertEquals(true, WipeSummary.of(listOf(cleaned)).isCompleteSuccess)
        assertEquals(false, WipeSummary.of(listOf(cleaned, NothingToRemoveResult)).isCompleteSuccess)
        assertEquals(false, WipeSummary.of(emptyList()).isCompleteSuccess)
    }

    // endregion Methods
}
