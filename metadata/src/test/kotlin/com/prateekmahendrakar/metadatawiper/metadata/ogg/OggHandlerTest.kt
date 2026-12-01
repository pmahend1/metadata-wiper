package com.prateekmahendrakar.metadatawiper.metadata.ogg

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
import com.prateekmahendrakar.metadatawiper.metadata.UnsupportedFileException
import com.prateekmahendrakar.metadatawiper.metadata.UnsupportedReason
import com.prateekmahendrakar.metadatawiper.metadata.audiotag.VorbisCommentReader
import com.prateekmahendrakar.metadatawiper.metadata.cover.CoverArt
import com.prateekmahendrakar.metadatawiper.metadata.cover.FlacPicture
import com.prateekmahendrakar.metadatawiper.metadata.flac.FlacBuilder
import com.prateekmahendrakar.metadatawiper.metadata.io.BinaryReader
import com.prateekmahendrakar.metadatawiper.metadata.io.ByteArrayChannel
import com.prateekmahendrakar.metadatawiper.metadata.ogg.OggBuilder.audioPackets
import com.prateekmahendrakar.metadatawiper.metadata.ogg.OggBuilder.comment
import com.prateekmahendrakar.metadatawiper.metadata.ogg.OggBuilder.lacing
import com.prateekmahendrakar.metadatawiper.metadata.ogg.OggBuilder.opus
import com.prateekmahendrakar.metadatawiper.metadata.ogg.OggBuilder.opusHead
import com.prateekmahendrakar.metadatawiper.metadata.ogg.OggBuilder.stream
import com.prateekmahendrakar.metadatawiper.metadata.ogg.OggBuilder.vorbis
import com.prateekmahendrakar.metadatawiper.metadata.ogg.OggBuilder.vorbisIdentification
import com.prateekmahendrakar.metadatawiper.metadata.ogg.OggBuilder.vorbisSetup
import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertThrows
import org.junit.Assert.assertTrue
import org.junit.Test
import java.util.Base64

class OggHandlerTest {

    // region State

    private val vorbisHarness = HandlerHarness(OggHandler(FileFormat.Ogg))
    private val opusHarness = HandlerHarness(OggHandler(FileFormat.Opus))
    private val removeAll = StripOptions(keepMediaInfo = false)

    // endregion State

    // region Fixtures

    @Test
    fun findsEveryTagInTheVorbisFixture() {
        val items = vorbisHarness.inspect(vorbisHarness.fixture("ogg-vorbis.ogg")).items

        vorbisHarness.assertHas(items, MetadataCategory.MediaInfo, MetadataLabel.TITLE, "Fixture Song")
        vorbisHarness.assertHas(items, MetadataCategory.MediaInfo, MetadataLabel.ARTIST, "Alice Example")
        vorbisHarness.assertHas(items, MetadataCategory.MediaInfo, MetadataLabel.ALBUM, "Fixture Demos")
        vorbisHarness.assertHas(items, MetadataCategory.DateTime, MetadataLabel.RECORDING_DATE, "2026-09-12")
        vorbisHarness.assertHas(items, MetadataCategory.Other, MetadataLabel.IMAGE_DESCRIPTION_PROPERTY, "Recorded at 12 Example Street")
        vorbisHarness.assertHas(items, MetadataCategory.Software, MetadataLabel.SOFTWARE, "Lavc vorbis")
    }

    @Test
    fun findsTheVoiceNoteLocationInTheOpusFixture() {
        val items = opusHarness.inspect(opusHarness.fixture("opus-voice.opus")).items

        opusHarness.assertHas(items, MetadataCategory.Location, MetadataLabel.GPS, "48.858217, 2.2945")
        opusHarness.assertHas(items, MetadataCategory.DateTime, MetadataLabel.RECORDING_DATE, "2026-09-12T12:30:00")
        opusHarness.assertHas(items, MetadataCategory.Software, MetadataLabel.SOFTWARE, "Fixture Voice 2.0")
    }

    @Test
    fun removesEveryCommentAndKeepsTheAudioPages() {
        for ((harness, name) in listOf(vorbisHarness to "ogg-vorbis.ogg", opusHarness to "opus-voice.opus")) {
            val input = harness.fixture(name)
            val (output, report) = harness.strip(input, removeAll)

            assertEquals(name, emptyList<MetadataItem>(), harness.inspect(output).items)
            assertEquals(name, emptyList<MetadataItem>(), report.kept)
            assertAudioPagesUnchanged(name, input, output)
            assertTrue(name, output.size < input.size)
            assertEquals(name, harness.inspect(input).format, FormatDetector.detect(ByteArrayChannel(output)))
            harness.assertNoText(name, output, "Alice Example", "Fixture Song", "Example Street", "48.858", "2026-09-12", "Fixture Voice", "Lavc")
        }
    }

    @Test
    fun keepsSongInfoByDefault() {
        val input = vorbisHarness.fixture("ogg-vorbis.ogg")
        val (output, report) = vorbisHarness.strip(input)
        val remaining = vorbisHarness.inspect(output).items

        assertTrue(remaining.toString(), remaining.all { it.category == MetadataCategory.MediaInfo })
        vorbisHarness.assertHas(remaining, MetadataCategory.MediaInfo, MetadataLabel.TITLE, "Fixture Song")
        vorbisHarness.assertHas(remaining, MetadataCategory.MediaInfo, MetadataLabel.ARTIST, "Alice Example")
        assertEquals(report.kept.map { it.label }.toSet(), remaining.map { it.label }.toSet())
        assertAudioPagesUnchanged("ogg-vorbis.ogg", input, output)
        vorbisHarness.assertNoText("ogg-vorbis.ogg", output, "Example Street", "2026-09-12", "Lavc")
    }

    @Test
    fun isIdempotent() {
        for ((harness, name) in listOf(vorbisHarness to "ogg-vorbis.ogg", opusHarness to "opus-voice.opus")) {
            for (options in listOf(StripOptions(), removeAll)) {
                val once = harness.strip(harness.fixture(name), options).first
                assertArrayEquals("$name $options", once, harness.strip(once, options).first)
            }
        }
    }

    // endregion Fixtures

    // region Comments

    @Test
    fun writesMinimalCommentHeaders() {
        val vorbisComment = headerPackets(vorbisHarness.strip(vorbis(), removeAll).first).first()
        assertArrayEquals("\u0003vorbis".toByteArray(Charsets.ISO_8859_1) + ByteArray(8) + byteArrayOf(1), vorbisComment)

        val opusPackets = headerPackets(opusHarness.strip(opus(), removeAll).first)
        assertArrayEquals("OpusTags".toByteArray(Charsets.ISO_8859_1) + ByteArray(8), opusPackets.single())
    }

    @Test
    fun keepsOnlySongFieldsWithAnEmptyVendor() {
        val input = vorbis(comment(OggCodec.Vorbis, "Xiph.Org libVorbis", "title=Song", "ARTIST=Band", "CONTACT=alice@example.com", "DATE=2026"))
        val output = vorbisHarness.strip(input).first
        val packets = headerPackets(output)
        val kept = VorbisCommentReader.read(packets.first().copyOfRange(7, packets.first().size))

        assertEquals("", kept.vendor)
        assertEquals(listOf("TITLE" to "Song", "ARTIST" to "Band"), kept.fields.map { it.name to it.value })
        assertEquals(1.toByte(), packets.first().last())
        assertArrayEquals(vorbisSetup, packets[1])
        vorbisHarness.assertNoText("comment", output, "alice@example.com", "libVorbis", "2026")
    }

    @Test
    fun keepsAnOpusCoverCleaned() {
        val photo = vorbisHarness.fixture("jpeg-camera.jpg")
        val encoded = Base64.getEncoder().encodeToString(FlacBuilder.picture(photo, "Front"))
        val input = opus(comment(OggCodec.Opus, "", "TITLE=Song", "METADATA_BLOCK_PICTURE=$encoded"))
        opusHarness.assertHas(opusHarness.inspect(input).items, MetadataCategory.Location, MetadataLabel.GPS, "48.858217, 2.294500")

        val output = opusHarness.strip(input).first
        val remaining = opusHarness.inspect(output).items
        opusHarness.assertHas(remaining, MetadataCategory.MediaInfo, MetadataLabel.COVER_ART, "Front")
        assertNull(remaining.firstOrNull { it.category == MetadataCategory.Location })

        val comment = VorbisCommentReader.read(headerPackets(output).single().copyOfRange(8, headerPackets(output).single().size))
        val cover = FlacPicture.parse(Base64.getDecoder().decode(comment.fields.last().value))!!
        assertTrue(CoverArt.inspect(cover.image) != null)
        assertTrue(cover.image.size < photo.size)
    }

    @Test
    fun repaginatesACommentSpanningThreePages() {
        val long = "COMMENT=" + "Notes from Alice. ".repeat(8000)
        val input = vorbis(comment(OggCodec.Vorbis, "vendor", "TITLE=Song", long), audio = audioPackets(20))
        assertEquals(1 + 3 + 20, pagesOf(input).size)

        val output = vorbisHarness.strip(input).first
        val pages = pagesOf(output)
        assertEquals(1 + 1 + 20, pages.size)
        assertEquals((0 until pages.size).toList(), pages.map { it.sequence })
        assertAudioPagesUnchanged("three pages", input, output)
        vorbisHarness.assertNoText("three pages", output, "Notes from Alice")
    }

    @Test
    fun reportsAndRemovesBinaryDataAfterOpusComments() {
        val input = opus(comment(OggCodec.Opus, "", "TITLE=Song", after = byteArrayOf(1) + "Alice's app state".toByteArray()))
        opusHarness.assertHas(opusHarness.inspect(input).items, MetadataCategory.Other, MetadataLabel.LEFTOVER_DATA)

        val output = opusHarness.strip(input).first
        opusHarness.assertNoText("binary data", output, "Alice")
        assertEquals(emptyList<MetadataItem>(), opusHarness.inspect(output).items.filter { it.category != MetadataCategory.MediaInfo })
    }

    @Test
    fun cutsADamagedCommentWhole() {
        val damaged = comment(OggCodec.Opus, "vendor", "TITLE=Song").copyOf(18)
        val inspection = opusHarness.inspect(opus(damaged))

        assertEquals(listOf(MetadataWarning(MetadataWarningKind.DamagedTag)), inspection.warnings)
        opusHarness.assertHas(inspection.items, MetadataCategory.Other, MetadataLabel.TAGS, "Vorbis")
        assertArrayEquals(opus(comment(OggCodec.Opus, "")), opusHarness.strip(opus(damaged)).first)
    }

    // endregion Comments

    // region Links

    @Test
    fun cleansEveryLinkOfAChainedFile() {
        val first = vorbis(comment(OggCodec.Vorbis, "vendor", "TITLE=One", "DATE=2025"), serial = 1)
        val second = vorbis(comment(OggCodec.Vorbis, "vendor", "TITLE=Two", "LOCATION=Alice's house"), audioPackets(4, seed = 20), serial = 2)
        val input = first + second
        val items = vorbisHarness.inspect(input).items
        vorbisHarness.assertHas(items, MetadataCategory.MediaInfo, MetadataLabel.TITLE, "One")
        vorbisHarness.assertHas(items, MetadataCategory.MediaInfo, MetadataLabel.TITLE, "Two")

        val output = vorbisHarness.strip(input, removeAll).first
        assertArrayEquals(vorbis(comment(OggCodec.Vorbis, ""), serial = 1) +
                          vorbis(comment(OggCodec.Vorbis, ""), audioPackets(4, seed = 20), serial = 2),
                          output)
        vorbisHarness.assertNoText("chain", output, "One", "Two", "Alice", "2025")
    }

    @Test
    fun refusesMultiplexedStreams() {
        val theora = "\u0080theora".toByteArray(Charsets.ISO_8859_1) + ByteArray(30)
        val theoraBos = OggPageWriter.page(OggPage.BEGINNING_OF_STREAM, 0, 99, 0, lacing(theora), theora)
        val vorbis = vorbis()
        val firstPageEnd = pagesOf(vorbis)[0].span.end.toInt()
        val secondPageEnd = pagesOf(vorbis)[1].span.end.toInt()
        val twoBeginnings = vorbis.copyOf(firstPageEnd) + theoraBos + vorbis.copyOfRange(firstPageEnd, vorbis.size)
        val interleaved = vorbis.copyOf(secondPageEnd) +
                          OggPageWriter.page(0, 0, 99, 1, lacing(theora), theora) +
                          vorbis.copyOfRange(secondPageEnd, vorbis.size)

        for ((name, input) in listOf("two beginnings" to twoBeginnings, "interleaved" to interleaved)) {
            val error = assertThrows(name, UnsupportedFileException::class.java) { vorbisHarness.inspect(input) }
            assertEquals(name, UnsupportedReason.NotYetSupported, error.reason)
        }
    }

    @Test
    fun refusesOtherCodecs() {
        val flac = "\u007FFLAC".toByteArray(Charsets.ISO_8859_1) + ByteArray(46)
        val input = stream(flac, listOf(ByteArray(20)))
        assertEquals(FileFormat.Ogg, FormatDetector.detect(ByteArrayChannel(input)))

        val error = assertThrows(UnsupportedFileException::class.java) { vorbisHarness.strip(input) }
        assertEquals(UnsupportedReason.NotYetSupported, error.reason)
    }

    // endregion Links

    // region Trailing data

    @Test
    fun trimsAndReportsDataAfterTheLastPage() {
        val audio = vorbis()
        val input = audio + "TAG".toByteArray() + ByteArray(125)
        vorbisHarness.assertHas(vorbisHarness.inspect(input).items, MetadataCategory.EmbeddedMedia, MetadataLabel.AFTER_AUDIO)
        assertArrayEquals(vorbisHarness.strip(audio).first, vorbisHarness.strip(input).first)
    }

    @Test
    fun rejectsDataBetweenPages() {
        val audio = vorbis()
        val lastPage = pagesOf(audio).last()
        val input = audio.copyOf(lastPage.start.toInt()) + ByteArray(10) + lastPage.bytes
        assertThrows(MalformedFileException::class.java) { vorbisHarness.inspect(input) }
    }

    // endregion Trailing data

    // region Malformed

    @Test
    fun rejectsABadCrc() {
        val input = vorbis()
        input[input.size - 1] = (input[input.size - 1] + 1).toByte()
        assertThrows(MalformedFileException::class.java) { vorbisHarness.inspect(input) }
        assertThrows(MalformedFileException::class.java) { vorbisHarness.strip(input) }
    }

    @Test
    fun rejectsBrokenHeaderLayout() {
        val audioOnSetupPage = stream(vorbisIdentification, listOf(comment(OggCodec.Vorbis, ""), vorbisSetup, ByteArray(30)), audio = emptyList())
        val noComment = stream(vorbisIdentification, listOf(vorbisSetup, vorbisSetup))
        val noSetup = stream(vorbisIdentification, listOf(comment(OggCodec.Vorbis, "")), audio = emptyList())
        val identificationSharesPage = OggPageWriter.page(OggPage.BEGINNING_OF_STREAM,
                                                          0,
                                                          1,
                                                          0,
                                                          lacing(opusHead) + lacing(ByteArray(10)),
                                                          opusHead + ByteArray(10))
        val unexpectedContinuation = run {
            val bytes = opus()
            val second = pagesOf(bytes)[1]
            val tags = second.bytes.copyOfRange(second.payloadOffset, second.bytes.size)
            val patched = OggPageWriter.page(OggPage.CONTINUED, 0, second.serial, second.sequence, lacing(tags), tags)
            bytes.copyOf(second.start.toInt()) + patched + bytes.copyOfRange(second.span.end.toInt(), bytes.size)
        }
        val cases = listOf("audio on the setup page" to audioOnSetupPage,
                           "no comment" to noComment,
                           "no setup" to noSetup,
                           "shared identification page" to identificationSharesPage,
                           "unexpected continuation" to unexpectedContinuation)
        for ((name, input) in cases) {
            assertThrows(name, MalformedFileException::class.java) { vorbisHarness.inspect(input) }
        }
    }

    @Test
    fun handlesEveryTruncationOfTheFixture() {
        val input = opusHarness.fixture("opus-voice.opus")
        val headersEnd = linkOf(input).headerSpan!!.end.toInt()
        for (length in 0 until headersEnd) {
            assertThrows("cut at $length", MalformedFileException::class.java) { opusHarness.inspect(input.copyOf(length)) }
        }
        for (length in headersEnd + 1 until input.size) {
            val truncated = input.copyOf(length)
            val (output, report) = opusHarness.strip(truncated, removeAll)
            assertTrue("cut at $length", output.size < length)
            assertEquals("cut at $length", 0, pagesOf(output).sumOf { it.bytes.size } - output.size)
            val endsOnAPage = pagesOf(truncated).last().span.end == length.toLong()
            assertEquals("cut at $length", endsOnAPage, report.removed.none { it.label == MetadataLabel.AFTER_AUDIO })
        }
    }

    // endregion Malformed

    // region Helpers

    private fun pagesOf(bytes: ByteArray): List<OggPage> {
        val reader = OggPageReader(BinaryReader(ByteArrayChannel(bytes)))
        return generateSequence(reader.read(0)) { reader.read(it.span.end) }.toList()
    }

    private fun linkOf(bytes: ByteArray): OggLink {
        val pages = pagesOf(bytes)
        return OggLink(pages.first()).also { link -> pages.drop(1).forEach { link.add(it) } }
    }

    private fun headerPackets(bytes: ByteArray): List<ByteArray> = linkOf(bytes).headerPackets

    // Payload, lacing, granule, serial and flags stay; sequence numbers follow on from the new header pages.
    private fun assertAudioPagesUnchanged(name: String,
                                          input: ByteArray,
                                          output: ByteArray) {
        val before = pagesOf(input).filter { it.start >= linkOf(input).headerSpan!!.end }
        val outputHeadersEnd = linkOf(output).headerSpan!!.end
        val after = pagesOf(output).filter { it.start >= outputHeadersEnd }
        val firstSequence = pagesOf(output).last { it.start < outputHeadersEnd }.sequence + 1

        assertEquals(name, before.size, after.size)
        assertEquals(name, outputHeadersEnd + after.sumOf { it.bytes.size.toLong() }, output.size.toLong())
        before.zip(after).forEachIndexed { index, (original, cleaned) ->
            assertArrayEquals(name, lacingAndPayload(original), lacingAndPayload(cleaned))
            assertEquals(name, original.granule, cleaned.granule)
            assertEquals(name, original.serial, cleaned.serial)
            assertEquals(name, original.headerType, cleaned.headerType)
            assertEquals(name, firstSequence + index, cleaned.sequence)
        }
    }

    private fun lacingAndPayload(page: OggPage): ByteArray = page.bytes.copyOfRange(OggPage.SEGMENT_COUNT_OFFSET, page.bytes.size)

    // endregion Helpers
}
