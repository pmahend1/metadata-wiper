package com.prateekmahendrakar.metadatawiper.ui

import com.prateekmahendrakar.metadatawiper.metadata.FileFormat
import org.junit.Assert.assertEquals
import org.junit.Test

class FileDetailsTextTest {

    // region Methods

    @Test
    fun formatsGoByTheirUsualNames() {
        assertEquals("JPEG", formatName(FileFormat.Jpeg))
        assertEquals("WebP", formatName(FileFormat.WebP))
        assertEquals("MOV", formatName(FileFormat.QuickTime))
        assertEquals("3GP", formatName(FileFormat.ThreeGpp))
        assertEquals("MKV", formatName(FileFormat.Matroska))
        assertEquals("WebM", formatName(FileFormat.WebM))
        assertEquals("MPEG-TS", formatName(FileFormat.MpegTs))
        assertEquals("MPEG-PS", formatName(FileFormat.MpegPs))
        assertEquals("Ogg", formatName(FileFormat.Ogg))
        assertEquals("Opus", formatName(FileFormat.Opus))
        assertEquals("AMR-WB", formatName(FileFormat.AmrWb))
        assertEquals("?", formatName(FileFormat.Unknown))
    }

    @Test
    fun everyFormatHasItsOwnName() {
        val names = FileFormat.entries.map { formatName(it) }

        assertEquals(names.size, names.toSet().size)
    }

    // endregion Methods
}
