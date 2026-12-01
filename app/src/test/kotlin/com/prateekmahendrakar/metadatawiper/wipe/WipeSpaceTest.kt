package com.prateekmahendrakar.metadatawiper.wipe

import com.prateekmahendrakar.metadatawiper.metadata.MediaKind
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class WipeSpaceTest {

    // region State

    private val headroom = WipeSpace.neededFor(MediaKind.Image, 0)
    private val megabyte = 1024L * 1024

    // endregion State

    // region Methods

    @Test
    fun savingOnlyNeedsRoomForTheLargestFile() {
        assertEquals(500L + headroom, WipeSpace.neededToSave(listOf(100L, 500L, 300L)))
    }

    @Test
    fun sharingNeedsRoomForEveryFile() {
        assertEquals(900L + headroom, WipeSpace.neededToShare(listOf(100L, 500L, 300L)))
    }

    @Test
    fun nothingToCleanNeedsNoSpace() {
        assertEquals(0L, WipeSpace.neededToSave(emptyList()))
        assertEquals(0L, WipeSpace.neededToShare(emptyList()))
    }

    @Test
    fun mediaIsNeverAllowedToGrow() {
        for (kind in listOf(MediaKind.Image, MediaKind.Video, MediaKind.Audio)) {
            assertEquals(kind.name, 500L, WipeSpace.maxOutputSize(kind, 500L))
            assertEquals(kind.name, 500L + headroom, WipeSpace.neededFor(kind, 500L))
        }
    }

    @Test
    fun aDocumentMayGrowByATenthAndAMegabyte() {
        assertEquals(110 * megabyte + megabyte, WipeSpace.maxOutputSize(MediaKind.Document, 100 * megabyte))
        assertEquals(megabyte, WipeSpace.maxOutputSize(MediaKind.Document, 0))
        assertTrue(WipeSpace.neededFor(MediaKind.Document, 100 * megabyte) > WipeSpace.neededFor(MediaKind.Image, 100 * megabyte))
    }

    // endregion Methods
}
