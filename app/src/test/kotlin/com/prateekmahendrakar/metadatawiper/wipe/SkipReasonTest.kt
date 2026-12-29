package com.prateekmahendrakar.metadatawiper.wipe

import com.prateekmahendrakar.metadatawiper.metadata.FileFormat
import com.prateekmahendrakar.metadatawiper.metadata.StripReport
import com.prateekmahendrakar.metadatawiper.metadata.UnsupportedReason
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class SkipReasonTest {

    // region State

    private val encrypted = SkipReason.Unsupported(UnsupportedReason.Encrypted)
    private val signed = SkipReason.Unsupported(UnsupportedReason.Signed)

    // endregion State

    // region Methods

    @Test
    fun aSelectedFileWithNoUnsupportedReasonIsDamaged() {
        assertEquals(SkipReason.Damaged, SkipReason.of(null as UnsupportedReason?))
        assertEquals(encrypted, SkipReason.of(UnsupportedReason.Encrypted))
    }

    @Test
    fun resultsMapToTheirReasonOrFailure() {
        assertEquals(encrypted, SkipReason.of(UnsupportedResult(FileFormat.Pdf, UnsupportedReason.Encrypted)))
        assertEquals(SkipReason.Failed(WipeFailure.WriteFailed), SkipReason.of(FailedResult(WipeFailure.WriteFailed)))
        assertEquals(SkipReason.Failed(WipeFailure.InsufficientSpace), SkipReason.of(FailedResult(WipeFailure.InsufficientSpace, 1024L)))
    }

    @Test
    fun aMalformedFailureCountsAsDamaged() {
        assertEquals(SkipReason.Damaged, SkipReason.of(FailedResult(WipeFailure.Malformed)))
    }

    @Test
    fun cleanedAndAlreadyCleanFilesWereNotSkipped() {
        assertNull(SkipReason.of(CleanedResult(StripReport(emptyList(), emptyList(), emptyList()))))
        assertNull(SkipReason.of(NothingToRemoveResult()))
    }

    @Test
    fun countsGroupTheLargestFirst() {
        val counts = SkipReason.counts(listOf(encrypted, SkipReason.Damaged, SkipReason.Damaged, signed, SkipReason.Damaged, signed))
        assertEquals(listOf(SkipReason.Damaged to 3, signed to 2, encrypted to 1), counts.toList())
    }

    @Test
    fun groupsOfTheSameSizeKeepTheirFirstFilesOrder() {
        val counts = SkipReason.counts(listOf(signed, encrypted, SkipReason.Damaged, encrypted, signed, SkipReason.Damaged))
        assertEquals(listOf(signed, encrypted, SkipReason.Damaged), counts.keys.toList())
    }

    @Test
    fun noSkippedFilesMeansNoGroups() {
        assertEquals(emptyMap<SkipReason, Int>(), SkipReason.counts(emptyList()))
    }

    // endregion Methods
}
