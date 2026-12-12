package com.prateekmahendrakar.metadatawiper.utils

import org.junit.Assert.assertEquals
import org.junit.Test

class ConstantsTest {

    // region Methods

    @Test
    fun thePickersOfferEveryKindOfFileTheAppCleans() {
        assertEquals(setOf("image/*", "video/*", "audio/*", "application/pdf"), Constants.PICKABLE_MIME_TYPES.toSet())
    }

    // endregion Methods
}
