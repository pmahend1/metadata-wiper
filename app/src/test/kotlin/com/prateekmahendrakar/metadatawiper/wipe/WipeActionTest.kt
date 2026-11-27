package com.prateekmahendrakar.metadatawiper.wipe

import org.junit.Assert.assertEquals
import org.junit.Test

// The save button's count is these rules summed over the batch.
class WipeActionTest {

    // region Methods

    @Test
    fun savingWritesOnlyFilesWithRemovableMetadata() {
        for (action in listOf(WipeAction.Saved, WipeAction.Replaced)) {
            assertEquals(true, action.writes(canBeCleaned = true, hasRemovableMetadata = true))
            assertEquals(false, action.writes(canBeCleaned = true, hasRemovableMetadata = false))
            assertEquals(false, action.writes(canBeCleaned = false, hasRemovableMetadata = false))
        }
    }

    @Test
    fun sharingAlsoWritesAlreadyCleanFiles() {
        assertEquals(true, WipeAction.Shared.writes(canBeCleaned = true, hasRemovableMetadata = true))
        assertEquals(true, WipeAction.Shared.writes(canBeCleaned = true, hasRemovableMetadata = false))
        assertEquals(false, WipeAction.Shared.writes(canBeCleaned = false, hasRemovableMetadata = false))
    }

    // endregion Methods
}
