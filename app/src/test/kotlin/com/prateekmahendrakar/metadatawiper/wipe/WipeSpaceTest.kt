package com.prateekmahendrakar.metadatawiper.wipe

import com.prateekmahendrakar.metadatawiper.metadata.MediaKind
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class WipeSpaceTest {

    // region State

    private val megabyte = 1024L * 1024
    private val minHeadroom = 8 * megabyte
    private val maxHeadroom = 64 * megabyte

    // endregion State

    // region Methods

    @Test
    fun savingOnlyNeedsRoomForTheLargestFile() {
        assertEquals(500L + minHeadroom, WipeSpace.neededToSave(listOf(100L, 500L, 300L)))
    }

    @Test
    fun sharingNeedsRoomForEveryFile() {
        assertEquals(900L + minHeadroom, WipeSpace.neededToShare(listOf(100L, 500L, 300L)))
    }

    @Test
    fun nothingToCleanNeedsNoSpace() {
        assertEquals(0L, WipeSpace.neededToSave(emptyList()))
        assertEquals(0L, WipeSpace.neededToShare(emptyList()))
    }

    @Test
    fun smallFilesGetTheMinimumHeadroom() {
        val audioSizes = listOf(3 * megabyte, 4 * megabyte, 2 * megabyte)
        assertEquals(4 * megabyte + minHeadroom, WipeSpace.neededToSave(audioSizes))
        assertEquals(4 * megabyte + minHeadroom, WipeSpace.neededFor(MediaKind.Audio, 4 * megabyte))
    }

    @Test
    fun aMidSizedVideoGetsAQuarterOfItsSize() {
        assertEquals(125 * megabyte, WipeSpace.neededFor(MediaKind.Video, 100 * megabyte))
        assertEquals(125 * megabyte, WipeSpace.neededToSave(listOf(100 * megabyte)))
    }

    @Test
    fun aLargeVideoGetsTheMaximumHeadroom() {
        assertEquals(1024 * megabyte + maxHeadroom, WipeSpace.neededFor(MediaKind.Video, 1024 * megabyte))
    }

    @Test
    fun sharingABatchScalesTheHeadroomToTheLargestFile() {
        val sizes = listOf(40 * megabyte, 100 * megabyte, 60 * megabyte)
        assertEquals(200 * megabyte + 25 * megabyte, WipeSpace.neededToShare(sizes))
    }

    // The note shows neededToSave for the largest file and the wipe checks neededFor each file, so the two must agree.
    @Test
    fun theNoteAndTheCheckAgreeForTheLargestFile() {
        for (size in listOf(1L, 10 * megabyte, 100 * megabyte, 2048 * megabyte)) {
            assertEquals(WipeSpace.neededFor(MediaKind.Video, size), WipeSpace.neededToSave(listOf(size / 2, size)))
        }
    }

    @Test
    fun mediaIsNeverAllowedToGrow() {
        for (kind in listOf(MediaKind.Image, MediaKind.Video, MediaKind.Audio)) {
            assertEquals(kind.name, 500L, WipeSpace.maxOutputSize(kind, 500L))
            assertEquals(kind.name, 500L + minHeadroom, WipeSpace.neededFor(kind, 500L))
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
