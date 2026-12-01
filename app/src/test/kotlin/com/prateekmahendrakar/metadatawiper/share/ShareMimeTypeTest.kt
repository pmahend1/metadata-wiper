package com.prateekmahendrakar.metadatawiper.share

import org.junit.Assert.assertEquals
import org.junit.Test

class ShareMimeTypeTest {

    // region Methods

    @Test
    fun usesTheExactTypeWhenThereIsOnlyOne() {
        assertEquals("video/mp4", ShareMimeType.commonTo(listOf("video/mp4", "video/mp4")))
        assertEquals("application/pdf", ShareMimeType.commonTo(listOf("application/pdf", "application/pdf")))
    }

    @Test
    fun widensToTheFamilyWhenTheFormatsDiffer() {
        assertEquals("image/*", ShareMimeType.commonTo(listOf("image/jpeg", "image/png")))
        assertEquals("video/*", ShareMimeType.commonTo(listOf("video/mp4", "video/quicktime")))
        assertEquals("audio/*", ShareMimeType.commonTo(listOf("audio/mpeg", "audio/mp4", "audio/aac")))
    }

    @Test
    fun widensToAnythingWhenTheFamiliesDiffer() {
        assertEquals("*/*", ShareMimeType.commonTo(listOf("image/jpeg", "video/mp4")))
        assertEquals("*/*", ShareMimeType.commonTo(listOf("audio/mpeg", "video/mp4")))
        assertEquals("*/*", ShareMimeType.commonTo(listOf("application/pdf", "image/jpeg")))
    }

    // endregion Methods
}
