package com.prateekmahendrakar.metadatawiper.ui

import android.app.Application
import com.prateekmahendrakar.metadatawiper.metadata.MetadataWarningKind
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment

@RunWith(RobolectricTestRunner::class)
class WarningTextTest {

    // region State

    private val application: Application = RuntimeEnvironment.getApplication()

    // endregion State

    // region Methods

    // Every string gets the same argument; the ones that take none ignore it.
    @Test
    fun everyWarningHasItsOwnText() {
        val texts = MetadataWarningKind.entries.map { application.getString(WarningText.of(it), "3") }

        assertTrue(texts.all { it.isNotBlank() })
        assertEquals(texts.size, texts.toSet().size)
    }

    // endregion Methods
}
