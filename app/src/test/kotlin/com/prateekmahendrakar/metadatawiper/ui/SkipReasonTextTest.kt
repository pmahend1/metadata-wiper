package com.prateekmahendrakar.metadatawiper.ui

import android.app.Application
import com.prateekmahendrakar.metadatawiper.metadata.UnsupportedReason
import com.prateekmahendrakar.metadatawiper.wipe.SkipReason
import com.prateekmahendrakar.metadatawiper.wipe.WipeFailure
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment

@RunWith(RobolectricTestRunner::class)
class SkipReasonTextTest {

    // region State

    private val application: Application = RuntimeEnvironment.getApplication()

    // endregion State

    // region Methods

    @Test
    fun everyReasonCountsItsFiles() {
        val reasons = UnsupportedReason.entries.map { SkipReason.Unsupported(it) } +
                      (WipeFailure.entries - WipeFailure.Malformed).map { SkipReason.Failed(it) } +
                      SkipReason.Damaged
        val texts = reasons.map { application.resources.getQuantityString(pluralOf(it), 2, 2) }

        assertTrue(texts.all { it.contains("2") })
        assertEquals(texts.size, texts.toSet().size)
    }

    @Test
    fun aMalformedFailureCountsAsDamaged() {
        assertEquals(pluralOf(SkipReason.Damaged), pluralOf(SkipReason.Failed(WipeFailure.Malformed)))
    }

    // endregion Methods
}
