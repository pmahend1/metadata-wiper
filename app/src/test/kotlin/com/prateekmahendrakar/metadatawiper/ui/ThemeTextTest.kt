package com.prateekmahendrakar.metadatawiper.ui

import android.app.Application
import com.prateekmahendrakar.metadatawiper.model.Theme
import org.junit.Assert.assertEquals
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment

@RunWith(RobolectricTestRunner::class)
class ThemeTextTest {

    // region Methods

    @Test
    fun everyThemeHasItsOwnLabel() {
        val application: Application = RuntimeEnvironment.getApplication()
        val labels = Theme.entries.map { application.getString(ThemeText.of(it)) }

        assertEquals(labels.size, labels.toSet().size)
    }

    // endregion Methods
}
