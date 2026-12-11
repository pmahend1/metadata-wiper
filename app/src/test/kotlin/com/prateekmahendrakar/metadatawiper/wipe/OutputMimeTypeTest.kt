package com.prateekmahendrakar.metadatawiper.wipe

import com.prateekmahendrakar.metadatawiper.metadata.FileFormat
import org.junit.Assert.assertEquals
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner

@RunWith(RobolectricTestRunner::class)
class OutputMimeTypeTest {

    // region Methods

    @Test
    fun theNameDecidesWhenTheSystemKnowsIt() {
        assertEquals("video/quicktime", OutputMimeType.of("clip.MOV", FileFormat.Mp4))
    }

    @Test
    fun theFormatDecidesOtherwise() {
        assertEquals(FileFormat.Jpeg.mimeType, OutputMimeType.of("photo", FileFormat.Jpeg))
        assertEquals(FileFormat.Png.mimeType, OutputMimeType.of("photo.unknownext", FileFormat.Png))
    }

    // endregion Methods
}
