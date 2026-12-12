package com.prateekmahendrakar.metadatawiper.metadata.movie

import com.prateekmahendrakar.metadatawiper.metadata.FileFormat
import com.prateekmahendrakar.metadatawiper.metadata.FormatDetector
import com.prateekmahendrakar.metadatawiper.metadata.HandlerHarness
import com.prateekmahendrakar.metadatawiper.metadata.MetadataCategory
import com.prateekmahendrakar.metadatawiper.metadata.MetadataItem
import com.prateekmahendrakar.metadatawiper.metadata.MetadataLabel
import com.prateekmahendrakar.metadatawiper.metadata.StripOptions
import com.prateekmahendrakar.metadatawiper.metadata.io.BinaryReader
import com.prateekmahendrakar.metadatawiper.metadata.io.ByteArrayChannel
import com.prateekmahendrakar.metadatawiper.metadata.isobmff.Box
import com.prateekmahendrakar.metadatawiper.metadata.isobmff.BoxReader
import com.prateekmahendrakar.metadatawiper.metadata.isobmff.TestBoxes.ascii
import com.prateekmahendrakar.metadatawiper.metadata.isobmff.TestBoxes.box
import com.prateekmahendrakar.metadatawiper.metadata.isobmff.TestBoxes.concat
import com.prateekmahendrakar.metadatawiper.metadata.isobmff.TestBoxes.fullBox
import com.prateekmahendrakar.metadatawiper.metadata.isobmff.TestBoxes.largeBox
import com.prateekmahendrakar.metadatawiper.metadata.isobmff.TestBoxes.u32
import com.prateekmahendrakar.metadatawiper.metadata.isobmff.TestBoxes.u64
import com.prateekmahendrakar.metadatawiper.metadata.isobmff.TestBoxes.u8
import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

// "Keep song and movie info" in MP4-family files: the movie's `udta` rebuilt in place with only its song info.
class MediaInfoUserDataTest {

    // region State

    private val m4a = HandlerHarness(IsoMediaHandler(FileFormat.M4a))
    private val mp4 = HandlerHarness(IsoMediaHandler(FileFormat.Mp4))
    private val removeAll = StripOptions(keepMediaInfo = false)
    private val audio = MovieTestTrack("soun", "mp4a", listOf(listOf(ByteArray(64) { 7 })))

    // endregion State

    // region Fixtures

    @Test
    fun detectsTheRecorderFixtureAsM4a() {
        assertEquals(FileFormat.M4a, FormatDetector.detect(ByteArrayChannel(m4a.fixture("m4a-recorder.m4a"))))
        assertEquals(FileFormat.Mp4, FormatDetector.detect(ByteArrayChannel(m4a.fixture("m4a-isom.m4a"))))
    }

    @Test
    fun keepsTheCoverOfARecordingAndRemovesItsLocation() {
        val input = m4a.fixture("m4a-recorder.m4a")
        val items = m4a.inspect(input).items
        m4a.assertHas(items, MetadataCategory.MediaInfo, MetadataLabel.COVER_ART)
        assertTrue(items.any { it.category == MetadataCategory.Location })

        val [output, report] = m4a.strip(input)
        assertEquals(input.size, output.size)
        assertEquals(listOf(MetadataLabel.COVER_ART), m4a.inspect(output).items.map { it.label })
        assertEquals(listOf(MetadataLabel.COVER_ART), report.kept.map { it.label })
        assertEquals(-1, indexOf(output, "48.858".toByteArray()))
        assertEquals(-1, indexOf(output, "Fixture Recorder".toByteArray()))
        assertOnlyUserDataChanged(input, output)
    }

    @Test
    fun keepsTheTitleArtistAndCoverOfAMovie() {
        val input = mp4.fixture("m4v-cover.m4v")
        val [output, _] = mp4.strip(input)
        val remaining = mp4.inspect(output).items

        assertEquals(setOf(MetadataLabel.TITLE, MetadataLabel.ARTIST, MetadataLabel.COVER_ART), remaining.map { it.label }.toSet())
        assertTrue(remaining.all { it.category == MetadataCategory.MediaInfo })
        assertOnlyUserDataChanged(input, output)
    }

    @Test
    fun removesSongInfoWhenAskedTo() {
        for ([harness, name] in listOf(m4a to "m4a-recorder.m4a", mp4 to "m4a-isom.m4a", mp4 to "m4v-cover.m4v")) {
            val output = harness.strip(harness.fixture(name), removeAll).first
            assertEquals(name, emptyList<MetadataItem>(), harness.inspect(output).items)
        }
    }

    @Test
    fun isIdempotent() {
        for ([harness, name] in listOf(m4a to "m4a-recorder.m4a", mp4 to "m4a-isom.m4a", mp4 to "m4v-cover.m4v")) {
            val once = harness.strip(harness.fixture(name)).first
            assertArrayEquals(name, once, harness.strip(once).first)
        }
    }

    // endregion Fixtures

    // region Synthetic

    @Test
    fun keepsSongInfoAndRemovesPurchaseDetailsAndCoverExif() {
        val photo = m4a.fixture("jpeg-camera.jpg")
        val input = movieWith(itemList(text("©nam", "Song"),
                                       text("apID", "buyer@example.com"),
                                       text("©ART", "Band"),
                                       box("----", fullBox("mean", 0, 0, ascii("com.apple.iTunes")), fullBox("name", 0, 0, ascii("iTunNORM")), data(1, ascii(" 0000"))),
                                       box("covr", data(13, photo))))
        val items = m4a.inspect(input).items

        m4a.assertHas(items, MetadataCategory.People, MetadataLabel.PURCHASER_ACCOUNT, "buyer@example.com")
        m4a.assertHas(items, MetadataCategory.Other, "iTunNORM", " 0000")
        m4a.assertHas(items, MetadataCategory.MediaInfo, MetadataLabel.TITLE, "Song")
        m4a.assertHas(items, MetadataCategory.MediaInfo, MetadataLabel.COVER_ART)
        m4a.assertHas(items, MetadataCategory.Location, MetadataLabel.GPS, "48.858217, 2.294500")

        val [output, _] = m4a.strip(input)
        val remaining = m4a.inspect(output).items
        assertEquals(input.size, output.size)
        assertEquals(setOf(MetadataLabel.TITLE, MetadataLabel.ARTIST, MetadataLabel.COVER_ART), remaining.filter { it.category == MetadataCategory.MediaInfo }.map { it.label }.toSet())
        assertTrue(remaining.toString(), remaining.all { StripOptions().keeps(it) })
        assertEquals(-1, indexOf(output, "buyer@example.com".toByteArray()))
        assertEquals(-1, indexOf(output, "iTunNORM".toByteArray()))
        assertEquals(listOf("meta", "free"), userDataChildren(output).map { it.type })
    }

    @Test
    fun lengthensTheHandlerWhenTooFewBytesAreLeftForPadding() {
        // QuickTime's 4-byte terminator after the last child is all that's left over once it's rebuilt.
        val input = movieWith(itemList(text("©nam", "Song")), terminator = u32(0))
        val [output, _] = m4a.strip(input)

        assertEquals(input.size, output.size)
        assertEquals(listOf("meta"), userDataChildren(output).map { it.type })
        m4a.assertHas(m4a.inspect(output).items, MetadataCategory.MediaInfo, MetadataLabel.TITLE, "Song")
        assertArrayEquals(output, m4a.strip(output).first)
    }

    @Test
    fun keepsNothingFromAnItemListThatIsNotITunes() {
        val input = movieWith(itemList(text("©nam", "Song"), handlerType = "mdta"))

        m4a.assertHas(m4a.inspect(input).items, MetadataCategory.Other, MetadataLabel.TITLE, "Song")
        assertEquals(emptyList<MetadataItem>(), m4a.inspect(m4a.strip(input).first).items)
    }

    @Test
    fun keepsNothingFromBoxesWithLargeHeadersOrALongHandler() {
        val list = box("ilst", text("©nam", "Song"))
        val largeUserData = MovieBuilder(listOf(audio)).apply {
            majorBrand = "M4A "
            moovExtras = listOf(largeBox("udta", itemList(text("©nam", "Song"))))
        }.build().bytes
        val largeMeta = concat(u32(1), ascii("meta"), u64(16L + 4 + handler("mdir").size + list.size), u32(0), handler("mdir"), list)
        val longHandler = fullBox("meta", 0, 0, handler("mdir", ByteArray(4096)), list)
        val inputs = mapOf("large udta" to largeUserData,
                           "large meta" to movieWith(largeMeta),
                           "long handler" to movieWith(longHandler))
        for ([name, input] in inputs) {
            assertTrue(name, m4a.inspect(input).items.none { it.category == MetadataCategory.MediaInfo })
            assertEquals(name, emptyList<MetadataItem>(), m4a.inspect(m4a.strip(input).first).items)
        }
    }

    @Test
    fun removesCoverArtItCannotClean() {
        val input = movieWith(itemList(text("©nam", "Song"), box("covr", data(27, "BM".toByteArray() + ByteArray(40)))))

        m4a.assertHas(m4a.inspect(input).items, MetadataCategory.Thumbnail, MetadataLabel.COVER_ART)
        assertEquals(listOf(MetadataLabel.TITLE), m4a.inspect(m4a.strip(input).first).items.map { it.label })
    }

    // endregion Synthetic

    // region Helpers

    private fun movieWith(meta: ByteArray,
                          terminator: ByteArray = ByteArray(0)): ByteArray {
        val movie = MovieBuilder(listOf(audio))
        movie.majorBrand = "M4A "
        movie.moovExtras = listOf(box("udta", meta, terminator))
        return movie.build().bytes
    }

    private fun itemList(vararg entries: ByteArray,
                         handlerType: String = "mdir"): ByteArray {
        return fullBox("meta", 0, 0, handler(handlerType), box("ilst", *entries))
    }

    private fun handler(handlerType: String,
                        name: ByteArray = ByteArray(0)): ByteArray {
        return fullBox("hdlr", 0, 0, u32(0), ascii(handlerType), ascii("appl"), u32(0), u32(0), name, u8(0))
    }

    private fun text(type: String,
                     value: String): ByteArray = box(type, data(1, value.toByteArray()))

    private fun data(type: Long,
                     payload: ByteArray): ByteArray = box("data", u32(type), u32(0), payload)

    private fun userDataChildren(bytes: ByteArray): List<Box> {
        val boxReader = BoxReader(BinaryReader(ByteArrayChannel(bytes)))
        val moov = boxReader.readTopLevel().boxes.single { it.type == "moov" }
        val udta = boxReader.readChildren(moov).single { it.type == "udta" }
        return boxReader.readChildren(udta)
    }

    // Every byte outside the movie's `udta` is as it was, apart from what any strip blanks elsewhere.
    private fun assertOnlyUserDataChanged(input: ByteArray,
                                          output: ByteArray) {
        val removed = mp4.strip(input, removeAll).first
        val boxReader = BoxReader(BinaryReader(ByteArrayChannel(input)))
        val moov = boxReader.readTopLevel().boxes.single { it.type == "moov" }
        val udta = boxReader.readChildren(moov).single { it.type == "udta" }
        for (index in input.indices) {
            if (index < udta.start || index >= udta.end) {
                assertEquals("byte $index", removed[index], output[index])
            }
        }
    }

    private fun indexOf(bytes: ByteArray,
                        part: ByteArray): Int {
        return (0..bytes.size - part.size).firstOrNull { start -> part.indices.all { bytes[start + it] == part[it] } } ?: -1
    }

    // endregion Helpers
}
