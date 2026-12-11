package com.prateekmahendrakar.metadatawiper.utils

import android.app.Application
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment
import org.robolectric.Shadows.shadowOf

@RunWith(RobolectricTestRunner::class)
class InstallSourceTest {

    // region State

    private val application: Application = RuntimeEnvironment.getApplication()

    // endregion State

    // region Methods

    @Test
    fun anAppInstalledByPlayIsFromGooglePlay() {
        shadowOf(application.packageManager).setInstallSourceInfo(application.packageName, Constants.GOOGLE_PLAY_PACKAGE, Constants.GOOGLE_PLAY_PACKAGE)

        assertTrue(InstallSource.isGooglePlay(application))
    }

    @Test
    fun anAppInstalledAnotherWayIsNot() {
        assertFalse(InstallSource.isGooglePlay(application))

        shadowOf(application.packageManager).setInstallSourceInfo(application.packageName, "org.fdroid.fdroid", "org.fdroid.fdroid")

        assertFalse(InstallSource.isGooglePlay(application))
    }

    // endregion Methods
}
