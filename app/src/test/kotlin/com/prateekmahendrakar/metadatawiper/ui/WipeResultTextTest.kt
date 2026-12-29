package com.prateekmahendrakar.metadatawiper.ui

import android.app.Application
import com.prateekmahendrakar.metadatawiper.R
import com.prateekmahendrakar.metadatawiper.metadata.FileFormat
import com.prateekmahendrakar.metadatawiper.metadata.StripReport
import com.prateekmahendrakar.metadatawiper.metadata.UnsupportedReason
import com.prateekmahendrakar.metadatawiper.wipe.CleanedResult
import com.prateekmahendrakar.metadatawiper.wipe.FailedResult
import com.prateekmahendrakar.metadatawiper.wipe.NothingToRemoveResult
import com.prateekmahendrakar.metadatawiper.wipe.UnsupportedResult
import com.prateekmahendrakar.metadatawiper.wipe.WipeFailure
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment

@RunWith(RobolectricTestRunner::class)
class WipeResultTextTest {

    // region State

    private val application: Application = RuntimeEnvironment.getApplication()

    // endregion State

    // region Methods

    @Test
    fun eachOutcomeHasItsStatus() {
        assertEquals(R.string.status_cleaned, WipeResultText.status(CleanedResult(StripReport(emptyList(), emptyList(), emptyList()))))
        assertEquals(R.string.status_nothing_to_remove, WipeResultText.status(NothingToRemoveResult()))
        assertEquals(R.string.status_unsupported, WipeResultText.status(UnsupportedResult(FileFormat.Unknown, UnsupportedReason.UnknownFormat)))
        assertEquals(R.string.status_failed, WipeResultText.status(FailedResult(WipeFailure.Unreadable)))
        assertEquals(R.string.status_canceled, WipeResultText.status(FailedResult(WipeFailure.Canceled)))
    }

    @Test
    fun everyFailureHasItsOwnMessage() {
        val messages = WipeFailure.entries.map { application.getString(WipeResultText.failure(it), "12 MB") }

        assertTrue(messages.all { it.isNotBlank() })
        assertEquals(messages.size, messages.toSet().size)
        assertTrue(application.getString(WipeResultText.failure(WipeFailure.InsufficientSpace), "12 MB").contains("12 MB"))
    }

    // endregion Methods
}
