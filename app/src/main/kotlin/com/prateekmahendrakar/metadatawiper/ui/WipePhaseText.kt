package com.prateekmahendrakar.metadatawiper.ui

import androidx.annotation.StringRes
import com.prateekmahendrakar.metadatawiper.R
import com.prateekmahendrakar.metadatawiper.wipe.WipePhase

object WipePhaseText {

    // region Methods

    @StringRes
    fun of(phase: WipePhase): Int {
        return when (phase) {
            WipePhase.Reading -> R.string.progress_reading
            WipePhase.Stripping -> R.string.progress_cleaning
            WipePhase.Verifying -> R.string.progress_checking
            WipePhase.Writing -> R.string.progress_saving
        }
    }

    // endregion Methods
}
