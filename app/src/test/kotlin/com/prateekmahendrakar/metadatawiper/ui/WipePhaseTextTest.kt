package com.prateekmahendrakar.metadatawiper.ui

import android.app.Application
import com.prateekmahendrakar.metadatawiper.wipe.WipePhase
import org.junit.Assert.assertEquals
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment

@RunWith(RobolectricTestRunner::class)
class WipePhaseTextTest {

    // region Methods

    @Test
    fun everyPhaseHasItsOwnLabel() {
        val application: Application = RuntimeEnvironment.getApplication()
        val labels = WipePhase.entries.map { application.getString(WipePhaseText.of(it)) }

        assertEquals(labels.size, labels.toSet().size)
    }

    // endregion Methods
}
