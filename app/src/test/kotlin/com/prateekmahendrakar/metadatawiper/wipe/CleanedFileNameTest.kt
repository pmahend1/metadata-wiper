package com.prateekmahendrakar.metadatawiper.wipe

import com.prateekmahendrakar.metadatawiper.metadata.FileFormat
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import kotlin.random.Random

class CleanedFileNameTest {

    // region Methods

    @Test
    fun replacesExtensionWithDetectedFormat() {
        assertEquals("IMG_1234_cleaned.jpg", CleanedFileName.of("IMG_1234.JPEG", FileFormat.Jpeg))
        assertEquals("photo_cleaned.png", CleanedFileName.of("photo.jpg", FileFormat.Png))
    }

    @Test
    fun keepsTheAudioNamesRecordersAndPlayersUse() {
        assertEquals("rec_cleaned.m4a", CleanedFileName.of("rec.m4a", FileFormat.Mp4))
        assertEquals("book_cleaned.m4b", CleanedFileName.of("book.M4B", FileFormat.M4a))
        assertEquals("call_cleaned.3ga", CleanedFileName.of("call.3ga", FileFormat.ThreeGpp))
        assertEquals("old_cleaned.mp2", CleanedFileName.of("old.mp2", FileFormat.Mp3))
        assertEquals("song_cleaned.oga", CleanedFileName.of("song.oga", FileFormat.Ogg))
        assertEquals("voice_cleaned.ogg", CleanedFileName.of("voice.ogg", FileFormat.Opus))
        assertEquals("note_cleaned.opus", CleanedFileName.of("note.opus", FileFormat.Opus))
        assertEquals("song_cleaned.ogg", CleanedFileName.of("song.opus", FileFormat.Ogg))
        assertEquals("song_cleaned.mp3", CleanedFileName.of("song.wav", FileFormat.Mp3))
        assertEquals("song_cleaned.m4a", CleanedFileName.of("song.mp4", FileFormat.M4a))
    }

    @Test
    fun keepsDotsInsideTheBaseName() {
        assertEquals("my.holiday_cleaned.jpg", CleanedFileName.of("my.holiday.jpg", FileFormat.Jpeg))
    }

    @Test
    fun addsExtensionWhenNameHasNone() {
        assertEquals("photo_cleaned.jpg", CleanedFileName.of("photo", FileFormat.Jpeg))
    }

    @Test
    fun fallsBackWhenNameIsMissingOrBlank() {
        assertEquals("file_cleaned.jpg", CleanedFileName.of(null, FileFormat.Jpeg))
        assertEquals("file_cleaned.jpg", CleanedFileName.of(".jpg", FileFormat.Jpeg))
        assertEquals("file_cleaned.jpg", CleanedFileName.of("", FileFormat.Jpeg))
    }

    @Test
    fun omitsExtensionForUnknownFormat() {
        assertEquals("notes_cleaned", CleanedFileName.of("notes.bin", FileFormat.Unknown))
    }

    @Test
    fun keepsAnAliasOfTheDetectedFormat() {
        assertEquals("clip_cleaned.m4v", CleanedFileName.of("clip.M4V", FileFormat.Mp4))
        assertEquals("clip_cleaned.mp4", CleanedFileName.of("clip.mp4", FileFormat.Mp4))
        assertEquals("00012_cleaned.mts", CleanedFileName.of("00012.MTS", FileFormat.MpegTs))
        assertEquals("clip_cleaned.m2ts", CleanedFileName.of("clip.m2ts", FileFormat.MpegTs))
        assertEquals("clip_cleaned.ts", CleanedFileName.of("clip.ts", FileFormat.MpegTs))
    }

    @Test
    fun ignoresAnAliasOfAnotherFormat() {
        assertEquals("clip_cleaned.mov", CleanedFileName.of("clip.m4v", FileFormat.QuickTime))
        assertEquals("clip_cleaned.mp4", CleanedFileName.of("clip.mov", FileFormat.Mp4))
    }

    @Test
    fun randomNameUsesHexDigitsAndDetectedExtension() {
        val name = CleanedFileName.random(FileFormat.Png, Random(42))
        assertTrue(name, Regex("[0-9a-f]{12}\\.png").matches(name))
    }

    @Test
    fun randomNameDiffersBetweenCalls() {
        val random = Random(7)
        assertNotEquals(CleanedFileName.random(FileFormat.Jpeg, random), CleanedFileName.random(FileFormat.Jpeg, random))
    }

    @Test
    fun forOutputDropsTheOriginalNameWhenRandomized() {
        assertEquals("IMG_20260912_143000_cleaned.jpg", CleanedFileName.forOutput("IMG_20260912_143000.jpg", FileFormat.Jpeg, randomize = false))
        assertFalse(CleanedFileName.forOutput("IMG_20260912_143000.jpg", FileFormat.Jpeg, randomize = true).contains("2026"))
    }

    // endregion Methods
}
