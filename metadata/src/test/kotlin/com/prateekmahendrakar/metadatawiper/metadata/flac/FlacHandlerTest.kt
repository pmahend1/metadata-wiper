package com.prateekmahendrakar.metadatawiper.metadata.flac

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
import com.prateekmahendrakar.metadatawiper.metadata.audiotag.Id3Builder.tag
import com.prateekmahendrakar.metadatawiper.metadata.audiotag.Id3Builder.textFrame
import com.prateekmahendrakar.metadatawiper.metadata.audiotag.TrailingTagBuilder
import com.prateekmahendrakar.metadatawiper.metadata.audiotag.VorbisCommentReader
import com.prateekmahendrakar.metadatawiper.metadata.cover.CoverArt
import com.prateekmahendrakar.metadatawiper.metadata.cover.FlacPicture
import com.prateekmahendrakar.metadatawiper.metadata.flac.FlacBuilder.block
import com.prateekmahendrakar.metadatawiper.metadata.flac.FlacBuilder.comment
import com.prateekmahendrakar.metadatawiper.metadata.flac.FlacBuilder.flac
import com.prateekmahendrakar.metadatawiper.metadata.flac.FlacBuilder.frames
import com.prateekmahendrakar.metadatawiper.metadata.flac.FlacBuilder.picture
import com.prateekmahendrakar.metadatawiper.metadata.flac.FlacBuilder.streamInfo
import com.prateekmahendrakar.metadatawiper.metadata.io.BinaryReader
import com.prateekmahendrakar.metadatawiper.metadata.io.ByteArrayChannel
import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertThrows
import org.junit.Assert.assertTrue
import org.junit.Test
import java.util.Base64
import kotlin.random.Random

class FlacHandlerTest {

    // region State

    private val harness = HandlerHarness(FlacHandler())
    private val removeAll = StripOptions(keepMediaInfo = false)
    private val info = streamInfo()

    private val streamInfoType = FlacBlockReader.STREAMINFO
    private val commentType = FlacBlockReader.VORBIS_COMMENT
    private val pictureType = FlacBlockReader.PICTURE

    // endregion State

    // region Fixture

    @Test
    fun findsEveryTagInTheFixture() {
        val items = harness.inspect(harness.fixture("flac-tags.flac")).items

        harness.assertHas(items, MetadataCategory.MediaInfo, MetadataLabel.TITLE, "Fixture Song")
        harness.assertHas(items, MetadataCategory.MediaInfo, MetadataLabel.ARTIST, "Alice Example")
        harness.assertHas(items, MetadataCategory.MediaInfo, MetadataLabel.ALBUM, "Fixture Demos")
        harness.assertHas(items, MetadataCategory.MediaInfo, MetadataLabel.COVER_ART)
        harness.assertHas(items, MetadataCategory.DateTime, MetadataLabel.RECORDING_DATE, "2026-09-12")
        harness.assertHas(items, MetadataCategory.Other, MetadataLabel.IMAGE_DESCRIPTION_PROPERTY, "Recorded at 12 Example Street")
        harness.assertHas(items, MetadataCategory.Location, MetadataLabel.GPS, "48.858217, 2.2945")
    }

    @Test
    fun removesEveryBlockButTheStreamInfoAndKeepsTheFrames() {
        val input = harness.fixture("flac-tags.flac")
        val [output, report] = harness.strip(input, removeAll)

        val blocks = FlacBlockReader(BinaryReader(ByteArrayChannel(output))).read(0)
        assertEquals(listOf(streamInfoType), blocks.map { it.type })
        assertTrue(blocks.single().isLast)
        assertArrayEquals(input.copyOfRange(4, 42).also { it[0] = 0x80.toByte() }, output.copyOfRange(4, 42))
        assertArrayEquals(audioOf(input), output.copyOfRange(42, output.size))
        assertEquals(emptyList<MetadataItem>(), harness.inspect(output).items)
        assertEquals(emptyList<MetadataItem>(), report.kept)
        harness.assertNoText("flac-tags.flac", output, "Alice Example", "Fixture Song", "Example Street", "48.858")
    }

    @Test
    fun keepsSongInfoAndCoverByDefault() {
        val input = harness.fixture("flac-tags.flac")
        val [output, report] = harness.strip(input)
        val remaining = harness.inspect(output).items

        assertTrue(remaining.toString(), remaining.all { it.category == MetadataCategory.MediaInfo })
        harness.assertHas(remaining, MetadataCategory.MediaInfo, MetadataLabel.TITLE, "Fixture Song")
        harness.assertHas(remaining, MetadataCategory.MediaInfo, MetadataLabel.COVER_ART)
        assertEquals(report.kept.map { it.label }.toSet(), remaining.map { it.label }.toSet())
        harness.assertNoText("flac-tags.flac", output, "Example Street", "2026-09-12", "48.858")
        assertArrayEquals(audioOf(input), output.copyOfRange(output.size - audioOf(input).size, output.size))
        assertEquals(FileFormat.Flac, FormatDetector.detect(ByteArrayChannel(output)))
    }

    @Test
    fun isIdempotent() {
        for (options in listOf(StripOptions(), removeAll)) {
            val once = harness.strip(harness.fixture("flac-tags.flac"), options).first
            assertArrayEquals("$options", once, harness.strip(once, options).first)
        }
    }

    // endregion Fixture

    // region Blocks

    @Test
    fun keepsTheSeekTableAndCueSheet() {
        val seekTable = Random(1).nextBytes(36)
        val cueSheet = Random(2).nextBytes(432)
        val input = flac(listOf(streamInfoType to info,
                                commentType to comment("libFLAC", "DATE=2026"),
                                FlacBlockReader.SEEKTABLE to seekTable,
                                FlacBlockReader.CUESHEET to cueSheet,
                                FlacBlockReader.PADDING to ByteArray(100)))
        val output = harness.strip(input).first

        val expected = "fLaC".toByteArray() +
                       block(streamInfoType, info) +
                       block(FlacBlockReader.SEEKTABLE, seekTable) +
                       block(FlacBlockReader.CUESHEET, cueSheet, isLast = true) +
                       frames
        assertArrayEquals(expected, output)
    }

    @Test
    fun keepsOnlySongFieldsWithAnEmptyVendor() {
        val input = flac(listOf(streamInfoType to info,
                                commentType to comment("reference libFLAC 1.4.3",
                                                       "title=Song",
                                                       "ARTIST=Band",
                                                       "TRACKNUMBER=3",
                                                       "CONTACT=alice@example.com",
                                                       "COMMENT=Ripped by Alice",
                                                       "REPLAYGAIN_TRACK_GAIN=-6.2 dB")))
        val inspection = harness.inspect(input)
        harness.assertHas(inspection.items, MetadataCategory.Software, MetadataLabel.SOFTWARE, "reference libFLAC 1.4.3")
        harness.assertHas(inspection.items, MetadataCategory.People, "CONTACT", "alice@example.com")
        harness.assertHas(inspection.items, MetadataCategory.Other, "REPLAYGAIN_TRACK_GAIN", "-6.2 dB")

        val output = harness.strip(input).first
        val blocks = FlacBlockReader(BinaryReader(ByteArrayChannel(output))).read(0)
        val kept = VorbisCommentReader.read(output.copyOfRange(blocks[1].dataStart.toInt(), blocks[1].span.end.toInt()))

        assertEquals("", kept.vendor)
        assertEquals(listOf("TITLE" to "Song", "ARTIST" to "Band", "TRACKNUMBER" to "3"), kept.fields.map { it.name to it.value })
        assertEquals("title=Song", String(kept.fields.first().entry))
        assertTrue(blocks.last().isLast)
        harness.assertNoText("comment", output, "alice@example.com", "Ripped", "libFLAC")
    }

    @Test
    fun cleansAKeptCover() {
        val photo = harness.fixture("jpeg-camera.jpg")
        val input = flac(listOf(streamInfoType to info, pictureType to picture(photo, "Front")))
        val items = harness.inspect(input).items

        harness.assertHas(items, MetadataCategory.MediaInfo, MetadataLabel.COVER_ART, "Front")
        harness.assertHas(items, MetadataCategory.Location, MetadataLabel.GPS, "48.858217, 2.294500")

        val output = harness.strip(input).first
        val remaining = harness.inspect(output).items
        harness.assertHas(remaining, MetadataCategory.MediaInfo, MetadataLabel.COVER_ART, "Front")
        assertNull(remaining.firstOrNull { it.category == MetadataCategory.Location })

        val blocks = FlacBlockReader(BinaryReader(ByteArrayChannel(output))).read(0)
        val cover = FlacPicture.parse(output.copyOfRange(blocks[1].dataStart.toInt(), blocks[1].span.end.toInt()))!!
        assertEquals("Front", cover.description)
        assertNotNull(CoverArt.inspect(cover.image))
        assertTrue(cover.image.size < photo.size)
    }

    @Test
    fun removesACoverItCannotClean() {
        val gif = "GIF89a".toByteArray() + ByteArray(32)
        val input = flac(listOf(streamInfoType to info, pictureType to picture(gif, mimeType = "image/gif")))

        harness.assertHas(harness.inspect(input).items, MetadataCategory.Thumbnail, MetadataLabel.COVER_ART)
        assertArrayEquals(flac(listOf(streamInfoType to info)), harness.strip(input).first)
    }

    @Test
    fun keepsACommentPictureCleaned() {
        val photo = harness.fixture("jpeg-camera.jpg")
        val encoded = Base64.getEncoder().encodeToString(picture(photo, "Front"))
        val input = flac(listOf(streamInfoType to info, commentType to comment("", "TITLE=Song", "METADATA_BLOCK_PICTURE=$encoded")))
        harness.assertHas(harness.inspect(input).items, MetadataCategory.Location, MetadataLabel.GPS, "48.858217, 2.294500")

        val output = harness.strip(input).first
        val remaining = harness.inspect(output).items
        harness.assertHas(remaining, MetadataCategory.MediaInfo, MetadataLabel.COVER_ART, "Front")
        assertTrue(remaining.toString(), remaining.all { StripOptions().keeps(it) })
        assertNull(remaining.firstOrNull { it.category == MetadataCategory.Location })
    }

    @Test
    fun removesACommentPictureThatIsntBase64() {
        val input = flac(listOf(streamInfoType to info, commentType to comment("", "TITLE=Song", "METADATA_BLOCK_PICTURE=!not base64!")))
        val output = harness.strip(input).first
        assertEquals(listOf(MetadataLabel.TITLE), harness.inspect(output).items.map { it.label })
        harness.assertNoText("picture", output, "not base64")
    }

    @Test
    fun reportsForeignMetadataAndLeftoverPadding() {
        val foreign = "riff".toByteArray() + "bext".toByteArray() + "Alice's recorder".toByteArray()
        val padding = ByteArray(64).also { "old title".toByteArray().copyInto(it) }
        val input = flac(listOf(streamInfoType to info,
                                FlacBlockReader.APPLICATION to foreign,
                                FlacBlockReader.PADDING to padding,
                                FlacBlockReader.PADDING to ByteArray(64),
                                9 to ByteArray(4)))
        val items = harness.inspect(input).items

        harness.assertHas(items, MetadataCategory.EmbeddedMedia, MetadataLabel.EMBEDDED_DATA, "riff")
        harness.assertHas(items, MetadataCategory.Other, MetadataLabel.LEFTOVER_DATA)
        harness.assertHas(items, MetadataCategory.Other, MetadataLabel.UNKNOWN_CHUNK, "9")
        assertEquals(3, items.size)
        assertArrayEquals(flac(listOf(streamInfoType to info)), harness.strip(input).first)
    }

    @Test
    fun keepsSongInfoFromTheFirstCommentOnly() {
        val input = flac(listOf(streamInfoType to info,
                                commentType to comment("", "TITLE=First"),
                                commentType to comment("", "TITLE=Second")))
        val items = harness.inspect(input).items

        harness.assertHas(items, MetadataCategory.MediaInfo, MetadataLabel.TITLE, "First")
        harness.assertHas(items, MetadataCategory.Other, MetadataLabel.TITLE, "Second")
        harness.assertNoText("second comment", harness.strip(input).first, "Second")
    }

    @Test
    fun cutsDataAfterTheLastFrame() {
        val content = Random(7).nextBytes(100)
        val lastFrames = mapOf("fixed sizes" to FlacBuilder.frame(3, content),
                               "1-byte sizes" to FlacBuilder.frame(3, content, sizeCodes = 0x6C, sizes = byteArrayOf(99, 44)),
                               "2-byte sizes" to FlacBuilder.frame(3, content, sizeCodes = 0x7D, sizes = byteArrayOf(9, 9, 9, 9)))
        for ([name, last] in lastFrames) {
            val clean = FlacBuilder.flac(listOf(FlacBlockReader.STREAMINFO to FlacBuilder.streamInfo()), frames + last)
            assertArrayEquals(name, clean, harness.strip(clean).first)
            val [output, report] = harness.strip(clean + "left over".toByteArray())
            assertArrayEquals(name, clean, output)
            harness.assertHas(report.removed, MetadataCategory.EmbeddedMedia, MetadataLabel.AFTER_AUDIO)
        }
    }

    @Test
    fun cutsADamagedCommentWhole() {
        val damaged = comment("vendor", "TITLE=Song").copyOf(20)
        val input = flac(listOf(streamInfoType to info, commentType to damaged))
        val inspection = harness.inspect(input)

        assertEquals(listOf(MetadataWarning(MetadataWarningKind.DamagedTag)), inspection.warnings)
        harness.assertHas(inspection.items, MetadataCategory.Other, MetadataLabel.TAGS, "Vorbis")
        assertArrayEquals(flac(listOf(streamInfoType to info)), harness.strip(input).first)
    }

    // endregion Blocks

    // region Tags around the stream

    @Test
    fun cutsId3TagsAroundTheStreamEvenWhenKeepingSongInfo() {
        val id3 = tag(listOf(textFrame("TIT2", "Title"), textFrame("TOWN", "Alice")))
        val audio = flac(listOf(streamInfoType to info))
        val input = id3 + audio + TrailingTagBuilder.ape(listOf(TrailingTagBuilder.apeText("Artist", "Band"))) +
                    TrailingTagBuilder.id3v1(title = "Title", year = "1999")
        assertEquals(FileFormat.Flac, FormatDetector.detect(ByteArrayChannel(input)))

        val [output, report] = harness.strip(input)
        assertArrayEquals(audio, output)
        assertEquals(emptyList<MetadataItem>(), report.kept)
        harness.assertHas(report.removed, MetadataCategory.Other, MetadataLabel.TITLE, "Title")
        harness.assertHas(report.removed, MetadataCategory.People, MetadataLabel.OWNER, "Alice")
    }

    // endregion Tags around the stream

    // region Malformed

    @Test
    fun rejectsBrokenStructure() {
        val noStreamInfo = flac(listOf(commentType to comment("", "TITLE=Song")))
        val pastTheEnd = "fLaC".toByteArray() + FlacBlockReader.header(streamInfoType, 34, isLast = true) + info.copyOf(20)
        val noFrames = flac(listOf(streamInfoType to info), audio = ByteArray(10))
        val invalidType = flac(listOf(streamInfoType to info, 127 to ByteArray(4)))
        for ([name, input] in listOf("no STREAMINFO" to noStreamInfo, "past the end" to pastTheEnd, "no frames" to noFrames, "type 127" to invalidType)) {
            assertThrows(name, MalformedFileException::class.java) { harness.inspect(input) }
            assertThrows(name, MalformedFileException::class.java) { harness.strip(input) }
        }
    }

    @Test
    fun rejectsBlocksWithoutASignature() {
        val input = "fLaX".toByteArray() + FlacBlockReader.header(streamInfoType, 34, isLast = true) + info
        assertThrows(MalformedFileException::class.java) { FlacBlockReader(BinaryReader(ByteArrayChannel(input))).read(0) }
    }

    @Test
    fun rejectsTooManyBlocks() {
        val blocks = listOf(streamInfoType to info) + List(FlacBlockReader.MAX_BLOCKS) { FlacBlockReader.PADDING to ByteArray(0) }
        assertThrows(MalformedFileException::class.java) { harness.inspect(flac(blocks)) }
    }

    @Test
    fun handlesEveryTruncationOfTheFixture() {
        val input = harness.fixture("flac-tags.flac")
        val audioStart = input.size - audioOf(input).size
        for (length in 0 until audioStart) {
            assertThrows("cut at $length", MalformedFileException::class.java) { harness.inspect(input.copyOf(length)) }
        }
        for (length in audioStart + 2 until input.size step 97) {
            val output = harness.strip(input.copyOf(length)).first
            assertTrue(output.size <= length)
        }
    }

    // endregion Malformed

    // region Helpers

    private fun audioOf(input: ByteArray): ByteArray {
        val blocks = FlacBlockReader(BinaryReader(ByteArrayChannel(input))).read(0)
        return input.copyOfRange(blocks.last().span.end.toInt(), input.size)
    }

    // endregion Helpers
}
