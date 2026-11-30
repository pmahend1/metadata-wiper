package com.prateekmahendrakar.metadatawiper.metadata.mpegaudio

import com.prateekmahendrakar.metadatawiper.metadata.FileFormat
import com.prateekmahendrakar.metadatawiper.metadata.FormatDetector
import com.prateekmahendrakar.metadatawiper.metadata.HandlerHarness
import com.prateekmahendrakar.metadatawiper.metadata.MalformedFileException
import com.prateekmahendrakar.metadatawiper.metadata.MetadataCategory
import com.prateekmahendrakar.metadatawiper.metadata.MetadataItem
import com.prateekmahendrakar.metadatawiper.metadata.MetadataLabel
import com.prateekmahendrakar.metadatawiper.metadata.MetadataWarning
import com.prateekmahendrakar.metadatawiper.metadata.MetadataWarningKind
import com.prateekmahendrakar.metadatawiper.metadata.StripOptions
import com.prateekmahendrakar.metadatawiper.metadata.audiotag.Id3Builder
import com.prateekmahendrakar.metadatawiper.metadata.audiotag.Id3Builder.LATIN1
import com.prateekmahendrakar.metadatawiper.metadata.audiotag.Id3Builder.frame
import com.prateekmahendrakar.metadatawiper.metadata.audiotag.Id3Builder.tag
import com.prateekmahendrakar.metadatawiper.metadata.audiotag.Id3Builder.textFrame
import com.prateekmahendrakar.metadatawiper.metadata.audiotag.Id3FrameDecoder
import com.prateekmahendrakar.metadatawiper.metadata.audiotag.Id3v2Reader
import com.prateekmahendrakar.metadatawiper.metadata.audiotag.TrailingTagBuilder
import com.prateekmahendrakar.metadatawiper.metadata.audiotag.TrailingTagReader
import com.prateekmahendrakar.metadatawiper.metadata.cover.CoverArt
import com.prateekmahendrakar.metadatawiper.metadata.io.ByteArrayChannel
import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertThrows
import org.junit.Assert.assertTrue
import org.junit.Test
import kotlin.random.Random

class MpegAudioHandlerTest {

    // region State

    private val mp3 = HandlerHarness(MpegAudioHandler(FileFormat.Mp3))
    private val aac = HandlerHarness(MpegAudioHandler(FileFormat.Aac))
    private val removeAll = StripOptions(keepMediaInfo = false)
    private val frames = AudioFrames.mp3Stream(6)

    // endregion State

    // region Fixtures

    @Test
    fun findsEveryTagInTheMp3Fixture() {
        val items = mp3.inspect(mp3.fixture("mp3-id3v24.mp3")).items

        mp3.assertHas(items, MetadataCategory.MediaInfo, MetadataLabel.TITLE, "Fixture Song")
        mp3.assertHas(items, MetadataCategory.MediaInfo, MetadataLabel.ARTIST, "Alice Example")
        mp3.assertHas(items, MetadataCategory.MediaInfo, MetadataLabel.ALBUM, "Fixture Demos")
        mp3.assertHas(items, MetadataCategory.MediaInfo, MetadataLabel.COVER_ART)
        mp3.assertHas(items, MetadataCategory.DateTime, MetadataLabel.RECORDING_DATE, "2026-09-12")
        mp3.assertHas(items, MetadataCategory.Other, MetadataLabel.COMMENT, "Recorded at 12 Example Street")
        mp3.assertHas(items, MetadataCategory.People, MetadataLabel.ENCODED_BY, "Fixture Encoder")
        mp3.assertHas(items, MetadataCategory.DateTime, MetadataLabel.RECORDING_DATE, "2026")
    }

    @Test
    fun removesEveryTagAndKeepsTheFramesByteForByte() {
        for ((harness, name) in listOf(mp3 to "mp3-id3v24.mp3", mp3 to "mp3-id3v23.mp3", aac to "aac-adts.aac")) {
            val input = harness.fixture(name)
            val (output, report) = harness.strip(input, removeAll)

            assertArrayEquals(name, frameSpan(input), output)
            assertEquals(name, emptyList<MetadataItem>(), harness.inspect(output).items)
            assertEquals(name, emptyList<MetadataItem>(), report.kept)
            assertNoText(name, output, "Alice Example", "Fixture Song", "Example Street", "Fixture Encoder")
        }
    }

    @Test
    fun keepsSongInfoByDefault() {
        val input = mp3.fixture("mp3-id3v24.mp3")
        val (output, report) = mp3.strip(input)
        val remaining = mp3.inspect(output).items

        assertTrue(remaining.isNotEmpty())
        assertTrue(remaining.toString(), remaining.all { it.category == MetadataCategory.MediaInfo })
        mp3.assertHas(remaining, MetadataCategory.MediaInfo, MetadataLabel.TITLE, "Fixture Song")
        mp3.assertHas(remaining, MetadataCategory.MediaInfo, MetadataLabel.COVER_ART)
        assertEquals(report.kept.map { it.label }.toSet(), remaining.map { it.label }.toSet())
        assertNoText("mp3-id3v24.mp3", output, "Example Street", "Fixture Encoder", "2026")
        assertTrue(indexOf(output, frameSpan(input)) > 0)
        assertEquals(FileFormat.Mp3, FormatDetector.detect(ByteArrayChannel(output)))
    }

    @Test
    fun keepsAnId3v1TagWithoutItsYearAndComment() {
        val input = frames + TrailingTagBuilder.id3v1(title = "Song", artist = "Band", year = "1999", comment = "Ripped by Alice", track = 3)
        val (output, _) = mp3.strip(input)

        val trailing = TrailingTagReader(ByteArrayChannel(output)).read().single()
        assertEquals(listOf("TIT2" to "Song", "TPE1" to "Band", "TRCK" to "3"), trailing.fields.map { it.key to it.value })
        assertArrayEquals(frames, output.copyOf(frames.size))
    }

    @Test
    fun cutsAnApeTagEvenWhenKeepingSongInfo() {
        val input = aac.fixture("aac-adts.aac")
        val (output, _) = aac.strip(input)

        assertTrue(TrailingTagReader(ByteArrayChannel(output)).read(Id3v2Reader(ByteArrayChannel(output)).leadingTagSpans().single().end).isEmpty())
        assertTrue(aac.inspect(output).items.all { it.category == MetadataCategory.MediaInfo })
    }

    @Test
    fun isIdempotent() {
        for ((harness, name) in listOf(mp3 to "mp3-id3v24.mp3", mp3 to "mp3-id3v23.mp3", aac to "aac-adts.aac")) {
            for (options in listOf(StripOptions(), removeAll)) {
                val once = harness.strip(harness.fixture(name), options).first
                assertArrayEquals("$name $options", once, harness.strip(once, options).first)
            }
        }
    }

    // endregion Fixtures

    // region Tags

    @Test
    fun rewritesTheTagWithOnlySongInfo() {
        val id3 = tag(listOf(textFrame("TIT2", "Title"),
                             textFrame("TOWN", "Alice"),
                             frame("PRIV", Id3Builder.latin1("WM/UniqueFileIdentifier") + ByteArray(16)),
                             textFrame("TPE1", "Band"),
                             frame("POPM", Id3Builder.latin1("alice@example.com") + byteArrayOf(-1, 0, 0, 0, 1))),
                       padding = 512)
        val (output, report) = mp3.strip(id3 + frames)
        val kept = Id3v2Reader(ByteArrayChannel(output)).read(0)

        assertEquals(listOf("TIT2" to "Title", "TPE1" to "Band"), kept.frames.map { it.id to it.value })
        assertFalse(kept.isDamaged)
        assertArrayEquals(frames, output.copyOfRange(kept.span.end.toInt(), output.size))
        assertEquals(setOf(MetadataLabel.OWNER, MetadataLabel.PRIVATE_DATA, MetadataLabel.RATING_EMAIL), report.removed.map { it.label }.toSet())
        assertNoText("rewritten tag", output, "alice@example.com", "Alice")
    }

    // The app rejects a cleaned copy larger than its original, so the padding after a rewritten tag must fit.
    @Test
    fun neverGrowsATagWithoutPadding() {
        val input = tag(listOf(textFrame("TIT2", "Title"))) + frames + TrailingTagBuilder.id3v1(title = "Title", year = "1999")
        val (output, report) = mp3.strip(input)

        assertTrue(report.removed.isNotEmpty())
        assertEquals(input.size, output.size)
        assertEquals("Title", Id3v2Reader(ByteArrayChannel(output)).read(0).frames.single().value)
    }

    @Test
    fun rewritesEveryTagVersion() {
        val v22 = tag(listOf(frame("TT2", byteArrayOf(0) + Id3Builder.latin1("Old"), majorVersion = 2),
                             frame("COM", byteArrayOf(0) + "eng".toByteArray() + Id3Builder.latin1("") + Id3Builder.latin1("note"), majorVersion = 2)),
                      majorVersion = 2)
        val v23 = tag(listOf(textFrame("TIT2", "ÿà title", majorVersion = 3), textFrame("TENC", "Bob", majorVersion = 3)),
                      majorVersion = 3,
                      unsynchronise = true)
        val iTunes = tag(listOf(frame("TIT2", byteArrayOf(3) + ByteArray(200) { 'a'.code.toByte() }, plainSize = true),
                                textFrame("TSSE", "iTunes")))
        for ((name, id3) in listOf("v2.2" to v22, "v2.3 unsynchronised" to v23, "v2.4 plain sizes" to iTunes)) {
            val output = mp3.strip(id3 + frames).first
            val kept = Id3v2Reader(ByteArrayChannel(output)).read(0)

            assertFalse(name, kept.isDamaged)
            assertEquals(name, listOf("TIT2"), kept.frames.map { it.id })
            assertArrayEquals(name, frames, output.copyOfRange(kept.span.end.toInt(), output.size))
        }
    }

    @Test
    fun doesNotKeepFramesWithFormatFlags() {
        val withDataLength = frame("TIT2", Id3Builder.u32(6) + byteArrayOf(3) + "Title".toByteArray(), flags = 0x0001)
        val items = mp3.inspect(tag(listOf(withDataLength)) + frames).items

        mp3.assertHas(items, MetadataCategory.Other, MetadataLabel.TITLE, "Title")
        assertArrayEquals(frames, mp3.strip(tag(listOf(withDataLength)) + frames).first)
    }

    @Test
    fun cleansKeptCoverArt() {
        val photo = mp3.fixture("jpeg-camera.jpg")
        val apic = frame("APIC", byteArrayOf(LATIN1.toByte()) + Id3Builder.latin1("image/jpeg") + byteArrayOf(3) + Id3Builder.latin1("Front") + photo)
        val input = tag(listOf(textFrame("TIT2", "Title"), apic)) + frames
        val items = mp3.inspect(input).items

        mp3.assertHas(items, MetadataCategory.MediaInfo, MetadataLabel.COVER_ART, "Front")
        mp3.assertHas(items, MetadataCategory.Location, MetadataLabel.GPS, "48.858217, 2.294500")

        val (output, _) = mp3.strip(input)
        val remaining = mp3.inspect(output).items
        mp3.assertHas(remaining, MetadataCategory.MediaInfo, MetadataLabel.COVER_ART, "Front")
        assertTrue(remaining.toString(), remaining.all { StripOptions().keeps(it) })
        assertNull(remaining.firstOrNull { it.category == MetadataCategory.Location })

        val cover = coverOf(output)
        assertNotNull(CoverArt.inspect(cover))
        assertTrue(cover.size < photo.size)
    }

    @Test
    fun removesCoverArtItCannotClean() {
        val gif = "GIF89a".toByteArray() + ByteArray(32)
        val apic = frame("APIC", byteArrayOf(LATIN1.toByte()) + Id3Builder.latin1("image/gif") + byteArrayOf(3) + Id3Builder.latin1("") + gif)
        val input = tag(listOf(textFrame("TIT2", "Title"), apic)) + frames

        mp3.assertHas(mp3.inspect(input).items, MetadataCategory.Thumbnail, MetadataLabel.COVER_ART)
        assertEquals(listOf("TIT2"), Id3v2Reader(ByteArrayChannel(mp3.strip(input).first)).read(0).frames.map { it.id })
    }

    @Test
    fun cutsADamagedTagWhole() {
        val damaged = tag(listOf(textFrame("TIT2", "Title"), Id3Builder.ascii("bad!") + ByteArray(20)))
        val input = damaged + frames
        val inspection = mp3.inspect(input)

        assertEquals(listOf(MetadataWarning(MetadataWarningKind.DamagedTag)), inspection.warnings)
        mp3.assertHas(inspection.items, MetadataCategory.Other, MetadataLabel.TITLE, "Title")
        assertArrayEquals(frames, mp3.strip(input).first)
    }

    @Test
    fun keepsSongInfoFromTheFirstOfStackedTagsOnly() {
        val input = tag(listOf(textFrame("TIT2", "First"))) + tag(listOf(textFrame("TIT2", "Second"))) + frames
        val output = mp3.strip(input).first

        assertEquals(listOf("First"), Id3v2Reader(ByteArrayChannel(output)).read(0).frames.map { it.value })
        assertEquals(1, Id3v2Reader(ByteArrayChannel(output)).leadingTagSpans().size)
    }

    // endregion Tags

    // region Frames

    @Test
    fun keepsJunkBetweenFramesWithAWarning() {
        val junk = ByteArray(37) { 0x55 }
        val audio = AudioFrames.mp3Stream(3) + junk + AudioFrames.mp3Stream(3)
        val (output, report) = mp3.strip(audio)

        assertArrayEquals(audio, output)
        assertEquals(listOf(MetadataWarning(MetadataWarningKind.UnreferencedDataKept, listOf("37"))), report.warnings)
    }

    @Test
    fun cutsTagsBetweenFramesAndDataAfterTheAudio() {
        val streamTag = tag(listOf(textFrame("TIT2", "Next song")))
        val after = ByteArray(300) { 0x11 }
        val input = AudioFrames.mp3Stream(3) + streamTag + AudioFrames.mp3Stream(3) + after
        val inspection = mp3.inspect(input)

        mp3.assertHas(inspection.items, MetadataCategory.Other, MetadataLabel.TAGS)
        mp3.assertHas(inspection.items, MetadataCategory.EmbeddedMedia, MetadataLabel.AFTER_AUDIO)
        assertArrayEquals(AudioFrames.mp3Stream(3) + AudioFrames.mp3Stream(3), mp3.strip(input).first)
    }

    @Test
    fun keepsATruncatedLastFrame() {
        val audio = frames.copyOf(frames.size - 100)
        val input = tag(listOf(textFrame("TCOM", "Composer"))) + audio

        assertArrayEquals(audio, mp3.strip(input, removeAll).first)
    }

    @Test
    fun walksAdtsFrames() {
        val audio = AudioFrames.adtsStream(5)
        val input = tag(listOf(textFrame("TIT2", "Title"))) + audio + TrailingTagBuilder.ape(listOf(TrailingTagBuilder.apeText("Artist", "Band")))

        assertArrayEquals(audio, aac.strip(input, removeAll).first)
    }

    // endregion Frames

    // region Malformed

    @Test
    fun rejectsATagWithNoAudioAfterIt() {
        val input = tag(listOf(textFrame("TIT2", "Title"))) + ByteArray(64)
        assertThrows(MalformedFileException::class.java) { mp3.inspect(input) }
        assertThrows(MalformedFileException::class.java) { mp3.strip(input) }
    }

    @Test
    fun handlesEveryTruncationOfTheFixture() {
        val input = mp3.fixture("mp3-id3v24.mp3")
        val random = Random(7)
        repeat(200) {
            val truncated = input.copyOf(random.nextInt(input.size))
            try {
                val output = mp3.strip(truncated).first
                assertTrue(output.size <= truncated.size)
            } catch (_: MalformedFileException) {
                // A cut inside the tag or before the first frame leaves no file to clean.
            }
        }
    }

    // endregion Malformed

    // region Helpers

    // The fixture's audio frames: everything between the leading ID3v2 tag and the trailing tags.
    private fun frameSpan(input: ByteArray): ByteArray {
        val channel = ByteArrayChannel(input)
        val start = Id3v2Reader(channel).leadingTagSpans().lastOrNull()?.end ?: 0L
        val end = TrailingTagReader(channel).read(start).minOfOrNull { it.span.start } ?: input.size.toLong()
        return input.copyOfRange(start.toInt(), end.toInt())
    }

    private fun coverOf(output: ByteArray): ByteArray {
        var cover: ByteArray? = null
        Id3v2Reader(ByteArrayChannel(output)).rewrite(0) { _, frame, payload ->
            if (frame.id == "APIC") {
                val bytes = payload()
                cover = bytes.copyOfRange(Id3FrameDecoder.pictureDataOffset(bytes, 4)!!, bytes.size)
            }
            null
        }
        return cover!!
    }

    private fun assertNoText(name: String,
                             output: ByteArray,
                             vararg texts: String) {
        for (text in texts) {
            for (charset in listOf(Charsets.ISO_8859_1, Charsets.UTF_16LE)) {
                assertEquals("$name still holds \"$text\"", -1, indexOf(output, text.toByteArray(charset)))
            }
        }
    }

    private fun indexOf(bytes: ByteArray,
                        part: ByteArray): Int {
        return (0..bytes.size - part.size).firstOrNull { start -> part.indices.all { bytes[start + it] == part[it] } } ?: -1
    }

    // endregion Helpers
}
