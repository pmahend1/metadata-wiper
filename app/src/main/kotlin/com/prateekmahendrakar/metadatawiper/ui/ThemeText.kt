package com.prateekmahendrakar.metadatawiper.ui

import androidx.annotation.StringRes
import com.prateekmahendrakar.metadatawiper.R
import com.prateekmahendrakar.metadatawiper.model.Theme

object ThemeText {

    // region Methods

    @StringRes
    fun of(theme: Theme): Int {
        return when (theme) {
            Theme.System -> R.string.theme_system
            Theme.Light -> R.string.theme_light
            Theme.Dark -> R.string.theme_dark
        }
    }

    // endregion Methods
}
