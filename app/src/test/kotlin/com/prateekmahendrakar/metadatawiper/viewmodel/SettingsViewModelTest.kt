package com.prateekmahendrakar.metadatawiper.viewmodel

import android.app.Application
import android.os.Looper
import com.prateekmahendrakar.metadatawiper.model.PrivacySettings
import com.prateekmahendrakar.metadatawiper.model.Theme
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment
import org.robolectric.Shadows.shadowOf

@RunWith(RobolectricTestRunner::class)
class SettingsViewModelTest {

    // region State

    private val application: Application = RuntimeEnvironment.getApplication()

    // endregion State

    // region Methods

    @Test
    fun nothingSavedGivesTheDefaults() {
        val settings = SettingsViewModel(application)

        assertEquals(Theme.System, settings.theme.value)
        assertFalse(settings.overwriteOriginal.value)
        assertEquals(PrivacySettings(), settings.privacy.value)
    }

    @Test
    fun everySettingIsSavedForTheNextLaunch() {
        val changed = PrivacySettings(keepColorProfile = false,
                                      keepOrientation = false,
                                      keepMediaInfo = false,
                                      randomizeFileNames = true)
        val settings = SettingsViewModel(application)
        settings.setTheme(Theme.Dark)
        settings.setOverwriteOriginal(true)
        settings.setKeepColorProfile(changed.keepColorProfile)
        settings.setKeepOrientation(changed.keepOrientation)
        settings.setKeepMediaInfo(changed.keepMediaInfo)
        settings.setRandomizeFileNames(changed.randomizeFileNames)
        shadowOf(Looper.getMainLooper()).idle()

        val relaunched = SettingsViewModel(application)

        assertEquals(changed, settings.privacy.value)
        assertEquals(Theme.Dark, relaunched.theme.value)
        assertTrue(relaunched.overwriteOriginal.value)
        assertEquals(changed, relaunched.privacy.value)
    }

    @Test
    fun privacySettingsMapToTheSameStripOptions() {
        val options = PrivacySettings(keepColorProfile = false, keepOrientation = true, keepMediaInfo = false).stripOptions

        assertFalse(options.keepColorProfile)
        assertTrue(options.keepOrientation)
        assertFalse(options.keepMediaInfo)
    }

    // endregion Methods
}
