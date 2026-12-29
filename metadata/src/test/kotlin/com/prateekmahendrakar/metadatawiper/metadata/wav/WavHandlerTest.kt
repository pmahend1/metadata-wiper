package com.prateekmahendrakar.metadatawiper.metadata.wav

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
import com.prateekmahendrakar.metadatawiper.metadata.audiotag.Id3v2Reader
import com.prateekmahendrakar.metadatawiper.metadata.audiotag.TrailingTagBuilder
import com.prateekmahendrakar.metadatawiper.metadata.io.BinaryReader
import com.prateekmahendrakar.metadatawiper.metadata.io.ByteArrayChannel
import com.prateekmahendrakar.metadatawiper.metadata.riff.RiffBuilder.ascii
import com.prateekmahendrakar.metadatawiper.metadata.riff.RiffBuilder.chunk
import com.prateekmahendrakar.metadatawiper.metadata.riff.RiffBuilder.list
import com.prateekmahendrakar.metadatawiper.metadata.riff.RiffBuilder.riff
import com.prateekmahendrakar.metadatawiper.metadata.riff.RiffBuilder.text
import com.prateekmahendrakar.metadatawiper.metadata.riff.RiffChunk
import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Assert.assertThrows
import org.junit.Assert.assertTrue
import org.junit.Test
import java.nio.ByteBuffer
import java.nio.ByteOrder
import kotlin.random.Random

class WavHandlerTest {

    // region State

    private val harness = HandlerHarness(WavHandler())
    private val removeAll = StripOptions(keepMediaInfo = false)

    // 8 kHz mono 16-bit PCM.
    private val format = chunk("fmt ", ByteBuffer.allocate(16).order(ByteOrder.LITTLE_ENDIAN)
                                                  .putShort(1).putShort(1).putInt(8000).putInt(16000).putShort(2).putShort(16)
                                                  .array())
    private val samples = Random(5).nextBytes(400)
    private val data = chunk("data", samples)

    // endregion State

    // region Fixture

    @Test
    fun findsEveryTagInTheFixture() {
        val items = harness.inspect(harness.fixture("wav-bwf.wav")).items

        harness.assertHas(items, MetadataCategory.Other, MetadataLabel.IMAGE_DESCRIPTION_PROPERTY, "Interview take 3")
        harness.assertHas(items, MetadataCategory.People, MetadataLabel.ORIGINATOR, "Fixture Field Recorder")
        harness.assertHas(items, MetadataCategory.Other, MetadataLabel.ORIGINATOR_REFERENCE, "FX0001")
        harness.assertHas(items, MetadataCategory.DateTime, MetadataLabel.RECORDING_DATE, "2026-09-12 12:30:00")
        harness.assertHas(items, MetadataCategory.Device, MetadataLabel.UMID, "060A2B340101010501010D4313000000AABBCCDDEEFF00110000000000000000")
        harness.assertHas(items, MetadataCategory.MediaInfo, MetadataLabel.TITLE, "Fixture Song")
        harness.assertHas(items, MetadataCategory.MediaInfo, MetadataLabel.ARTIST, "Alice Example")
        harness.assertHas(items, MetadataCategory.MediaInfo, MetadataLabel.ALBUM, "Fixture Demos")
        harness.assertHas(items, MetadataCategory.Other, MetadataLabel.COMMENT, "Recorded at 12 Example Street")
        harness.assertHas(items, MetadataCategory.DateTime, MetadataLabel.CREATION_TIME, "2026-09-12")
    }

    @Test
    fun removesEveryChunkButTheFormatAndAudio() {
        val input = harness.fixture("wav-bwf.wav")
        val [output, report] = harness.strip(input, removeAll)

        assertArrayEquals(riff("WAVE", chunkOf(input, "fmt "), chunkOf(input, "data")), output)
        assertEquals(emptyList<MetadataItem>(), harness.inspect(output).items)
        assertEquals(emptyList<MetadataItem>(), report.kept)
        harness.assertNoText("wav-bwf.wav", output, "Alice Example", "Fixture Song", "Example Street", "Fixture Field Recorder", "FX0001")
    }

    @Test
    fun keepsSongInfoByDefault() {
        val input = harness.fixture("wav-bwf.wav")
        val [output, report] = harness.strip(input)
        val remaining = harness.inspect(output).items

        assertEquals(listOf(MetadataLabel.ARTIST, MetadataLabel.TITLE, MetadataLabel.ALBUM), remaining.map { it.label })
        assertTrue(remaining.toString(), remaining.all { it.category == MetadataCategory.MediaInfo })
        assertEquals(report.kept.map { it.label }.toSet(), remaining.map { it.label }.toSet())
        harness.assertNoText("wav-bwf.wav", output, "Example Street", "2026", "Fixture Field Recorder")
        assertArrayEquals(chunkOf(input, "data"), chunkOf(output, "data"))
        assertEquals(output.size - 8L, riffSize(output))
    }

    @Test
    fun isIdempotent() {
        for (options in listOf(StripOptions(), removeAll)) {
            val once = harness.strip(harness.fixture("wav-bwf.wav"), options).first
            assertArrayEquals("$options", once, harness.strip(once, options).first)
        }
    }

    // endregion Fixture

    // region Chunks

    @Test
    fun keepsPlaybackChunksAndCutsTheRest() {
        val cue = chunk("cue ", Random(1).nextBytes(28))
        val input = riff("WAVE",
                         chunk("JUNK", ByteArray(28)),
                         format,
                         chunk("iXML", "<BWFXML><PROJECT>Alice</PROJECT></BWFXML>".toByteArray()),
                         chunk("_PMX", "<x:xmpmeta>Alice</x:xmpmeta>".toByteArray()),
                         chunk("umid", Random(2).nextBytes(64)),
                         data,
                         cue,
                         list("adtl", chunk("labl", ByteArray(4) + text("Alice's answer"))),
                         chunk("PAD ", "old".toByteArray() + ByteArray(13)),
                         chunk("abcd", ByteArray(3)))
        val items = harness.inspect(input).items

        harness.assertHas(items, MetadataCategory.Other, MetadataLabel.XML_METADATA, "iXML")
        harness.assertHas(items, MetadataCategory.Other, MetadataLabel.XMP)
        harness.assertHas(items, MetadataCategory.Device, MetadataLabel.UMID)
        harness.assertHas(items, MetadataCategory.Other, MetadataLabel.CUE_LABELS)
        harness.assertHas(items, MetadataCategory.Other, MetadataLabel.LEFTOVER_DATA)
        harness.assertHas(items, MetadataCategory.Other, MetadataLabel.UNKNOWN_CHUNK, "abcd")
        assertEquals(6, items.size)
        assertArrayEquals(riff("WAVE", format, data, cue), harness.strip(input).first)
    }

    // `PEAK` is a version, the time it was measured, then each channel's peak.
    @Test
    fun zeroesTheTimePeaksWereMeasured() {
        val input = riff("WAVE", format, chunk("PEAK", u32(1) + u32(0x6512_3456) + u32(7) + u32(8)), data)
        val [output, report] = harness.strip(input)
        harness.assertHas(report.removed, MetadataCategory.DateTime, MetadataLabel.TIMESTAMP)
        assertArrayEquals(riff("WAVE", format, chunk("PEAK", u32(1) + u32(0) + u32(7) + u32(8)), data), output)
    }

    @Test
    fun rewritesAnId3ChunkWithOnlySongInfo() {
        val id3 = tag(listOf(textFrame("TIT2", "Title"), textFrame("TOWN", "Alice")), padding = 64)
        val input = riff("WAVE", format, data, chunk("id3 ", id3), chunk("ID3 ", tag(listOf(textFrame("TIT2", "Second")))))

        val output = harness.strip(input).first
        val kept = chunkOf(output, "id3 ")
        assertEquals(listOf("TIT2" to "Title"), Id3v2Reader(ByteArrayChannel(kept.copyOfRange(8, kept.size))).read(0).frames.map { it.id to it.value })
        harness.assertNoText("id3 chunk", output, "Alice", "Second")
        assertEquals(output.size - 8L, riffSize(output))

        assertArrayEquals(riff("WAVE", format, data), harness.strip(input, removeAll).first)
    }

    @Test
    fun cutsAnId3ChunkItCannotRead() {
        val input = riff("WAVE", format, data, chunk("id3 ", "not a tag".toByteArray()))
        val inspection = harness.inspect(input)

        assertEquals(listOf(MetadataWarning(MetadataWarningKind.DamagedTag)), inspection.warnings)
        assertArrayEquals(riff("WAVE", format, data), harness.strip(input).first)
    }

    // An ID3 header that claims more than its chunk holds; an empty bext; a list of an unknown type; bytes too few to be a chunk.
    @Test
    fun cutsChunksItCanOnlyName() {
        val damagedId3 = chunk("id3 ", ascii("ID3") + byteArrayOf(3, 0, 0, 0, 0, 0x10, 0))
        val input = chunk("RIFF", ascii("WAVE") + format + damagedId3 + chunk("bext", ByteArray(602)) + list("abcd", ByteArray(4)) + data + ByteArray(4) { 1 })
        val inspection = harness.inspect(input)

        assertEquals(listOf(MetadataItem(MetadataCategory.Other, MetadataLabel.TAGS, "ID3v2", 10),
                            MetadataItem(MetadataCategory.Other, MetadataLabel.TAGS, "bext", 602),
                            MetadataItem(MetadataCategory.Other, MetadataLabel.UNKNOWN_CHUNK, "abcd", 8),
                            MetadataItem(MetadataCategory.Other, MetadataLabel.LEFTOVER_DATA, byteSize = 4)),
                     inspection.items)
        assertEquals(listOf(MetadataWarning(MetadataWarningKind.DamagedTag)), inspection.warnings)
        assertArrayEquals(riff("WAVE", format, data), harness.strip(input).first)
    }

    @Test
    fun keepsSongInfoFromTheFirstInfoListOnly() {
        val input = riff("WAVE",
                         format,
                         list("INFO", chunk("INAM", text("First")), chunk("ICMT", text("Note"))),
                         data,
                         list("INFO", chunk("INAM", text("Second"))))
        val output = harness.strip(input).first

        assertArrayEquals(riff("WAVE", format, list("INFO", chunk("INAM", text("First"))), data), output)
    }

    @Test
    fun cutsTagsAndDataAfterTheRiff() {
        val wave = riff("WAVE", format, data)
        val input = wave + ByteArray(10) { 7 } + TrailingTagBuilder.id3v1(title = "Title", artist = "Alice")
        val items = harness.inspect(input).items

        harness.assertHas(items, MetadataCategory.People, MetadataLabel.ARTIST, "Alice")
        harness.assertHas(items, MetadataCategory.EmbeddedMedia, MetadataLabel.AFTER_AUDIO)
        assertArrayEquals(wave, harness.strip(input).first)
    }

    // A broadcast cart, a display chunk and a list too short to have a type.
    @Test
    fun cutsCartDisplayAndUntypedListChunks() {
        val input = riff("WAVE", format, chunk("cart", ascii("Alice's station")), chunk("DISP", ByteArray(6) { 1 }), chunk("LIST", ByteArray(2)), data)

        assertEquals(listOf(MetadataItem(MetadataCategory.Other, MetadataLabel.TAGS, "cart", 15),
                            MetadataItem(MetadataCategory.EmbeddedMedia, MetadataLabel.EMBEDDED_DATA, "DISP", 6),
                            MetadataItem(MetadataCategory.Other, MetadataLabel.UNKNOWN_CHUNK, "", 2)),
                     harness.inspect(input).items)
        assertArrayEquals(riff("WAVE", format, data), harness.strip(input).first)
    }

    // Zeros after the RIFF hold nothing to list, and neither does a tag that starts right where the RIFF ends.
    @Test
    fun cutsWhatFollowsTheRiffWithoutListingEmptyBytes() {
        val wave = riff("WAVE", format, data)
        for (after in listOf(ByteArray(10), TrailingTagBuilder.id3v1(title = "Title"))) {
            val [output, report] = harness.strip(wave + after)

            assertArrayEquals(wave, output)
            assertTrue(report.removed.none { it.label == MetadataLabel.AFTER_AUDIO })
        }
    }

    // endregion Chunks

    // region Sizes

    @Test
    fun rewritesTheDs64SizeOfAnRf64File() {
        for (id in listOf("RF64", "BW64")) {
            val info = list("INFO", chunk("ICMT", text("Recorded by Alice")))
            val input = rf64(id, format + info + rf64Data())
            val output = harness.strip(input).first

            assertArrayEquals(id, rf64(id, format + rf64Data()), output)
            assertEquals(id, output.size - 8L, ByteBuffer.wrap(output, 20, 8).order(ByteOrder.LITTLE_ENDIAN).long)
        }
    }

    @Test
    fun readsChunkSizesFromTheDs64Table() {
        val info = list("INFO", chunk("ICMT", text("Recorded by Alice")))
        val unsizedInfo = info.copyOf().also { ByteBuffer.wrap(it, 4, 4).order(ByteOrder.LITTLE_ENDIAN).putInt(-1) }
        val body = format + unsizedInfo + rf64Data()
        val table = ascii("LIST") + ByteBuffer.allocate(8).order(ByteOrder.LITTLE_ENDIAN).putLong(info.size - 8L).array()
        val input = header("RF64", 0xFFFFFFFFL) + ds64(4L + 48 + body.size, tableLength = 1, table = table) + body

        val output = harness.strip(input).first
        assertEquals(input.size - info.size, output.size)
        harness.assertNoText("RF64", output, "Alice")
    }

    // A writer that knows the size fits in 32 bits can put it in the header, and then the header's is the one rewritten.
    @Test
    fun rewritesTheHeaderSizeOfAnRf64FileThatHasOne() {
        val body = format + list("INFO", chunk("ICMT", text("Recorded by Alice"))) + ascii("data") + u32(samples.size.toLong()) + samples
        val input = header("RF64", 4L + 36 + body.size) + ds64(4L + 36 + body.size) + body

        val output = harness.strip(input).first
        assertEquals(output.size - 8L, riffSize(output))
        harness.assertNoText("RF64", output, "Alice")
    }

    @Test
    fun keepsAudioThatRunsToTheEndOfAnUnfinishedRecording() {
        val info = list("INFO", chunk("ICMT", text("Recorded by Alice")))
        for ([riffSize, dataSize] in listOf(0L to 0L, 0xFFFFFFFFL to 0xFFFFFFFFL, 4L + format.size + info.size + 8 to 0L)) {
            val input = header("RIFF", riffSize) + format + info + ascii("data") + u32(dataSize) + samples
            val output = harness.strip(input).first

            assertArrayEquals("$riffSize/$dataSize", header("RIFF", riffSize) + format + ascii("data") + u32(dataSize) + samples, output)
        }
    }

    @Test
    fun acceptsALastChunkMissingItsPadByte() {
        val odd = chunk("data", samples.copyOf(399))
        val input = riff("WAVE", format, list("INFO", chunk("ICMT", text("Note"))), odd).let { it.copyOf(it.size - 1) }
        ByteBuffer.wrap(input, 4, 4).order(ByteOrder.LITTLE_ENDIAN).putInt(input.size - 8)

        val output = harness.strip(input).first
        assertArrayEquals(riff("WAVE", format, odd).let { it.copyOf(it.size - 1) }.also { fixRiffSize(it) }, output)
    }

    // endregion Sizes

    // region Malformed

    @Test
    fun rejectsBrokenStructure() {
        val pastTheEnd = riff("WAVE", format, data).let { it.copyOf(it.size - 20) }
        val chunkPastTheEnd = riff("WAVE", format, chunk("LIST", ByteArray(4))).also { ByteBuffer.wrap(it, 28 + 4, 4).order(ByteOrder.LITTLE_ENDIAN).putInt(100) }
        val noDs64 = header("RF64", 0xFFFFFFFFL) + format + data
        val cases = listOf("no format" to riff("WAVE", data),
                           "no data" to riff("WAVE", format),
                           "RIFF past the end" to pastTheEnd,
                           "chunk past the end" to chunkPastTheEnd,
                           "RF64 without ds64" to noDs64,
                           "not WAVE" to riff("AVI ", format, data))
        for ([name, input] in cases) {
            assertThrows(name, MalformedFileException::class.java) { harness.inspect(input) }
            assertThrows(name, MalformedFileException::class.java) { harness.strip(input) }
        }
    }

    @Test
    fun rejectsBrokenSizes() {
        val chunkPastTheEnd = riff("WAVE", format, data, chunk("LIST", ByteArray(4)))
        ByteBuffer.wrap(chunkPastTheEnd, 12 + format.size + data.size + 4, 4).order(ByteOrder.LITTLE_ENDIAN).putInt(100)
        val body = format + rf64Data()
        val junk = ByteArray(65_536 * 8).also { bytes -> (bytes.indices step 8).forEach { ascii("JUNK").copyInto(bytes, it) } }
        val cases = mapOf("runs past the end of the file" to chunkPastTheEnd,
                          "the file is shorter" to header("RF64", 1_000_000) + ds64(4L + 36 + body.size) + body,
                          "ds64 table runs past" to header("RF64", 0xFFFFFFFFL) + ds64(4L + 36 + body.size, tableLength = 5) + body,
                          "more than 65536 chunks" to chunk("RIFF", ascii("WAVE") + format + data + junk))
        for ([message, input] in cases) {
            val failure = assertThrows(message, MalformedFileException::class.java) { harness.inspect(input) }
            assertTrue("$message: ${failure.message}", failure.message!!.contains(message))
        }
    }

    @Test
    fun handlesEveryTruncationOfTheFixture() {
        val input = harness.fixture("wav-bwf.wav")
        for (length in input.indices step 13) {
            try {
                val output = harness.strip(input.copyOf(length)).first
                assertTrue(output.size <= length)
            } catch (_: MalformedFileException) {
                // A cut RIFF no longer holds what its header declares.
            }
        }
    }

    @Test
    fun rejectsBrokenRf64Headers() {
        val body = format + rf64Data()
        val info = list("INFO", chunk("ICMT", text("Recorded by Alice")))
        val unsizedInfo = info.copyOf().also { ByteBuffer.wrap(it, 4, 4).order(ByteOrder.LITTLE_ENDIAN).putInt(-1) }
        val cases = mapOf("Not a WAVE file" to header("RIFX", 4L + body.size) + body,
                          "valid ds64" to header("RF64", 0xFFFFFFFFL) + chunk("ds64", ByteArray(20)) + ByteArray(8) + body,
                          "valid ds64 " to header("RF64", 0xFFFFFFFFL) + ascii("ds64") + u32(1000) + ByteArray(28) + body,
                          "no size for 'LIST'" to header("RF64", 0xFFFFFFFFL) + ds64(4L + 36 + unsizedInfo.size + body.size) + unsizedInfo + body)
        for ([message, input] in cases) {
            val failure = assertThrows(message, MalformedFileException::class.java) { harness.inspect(input) }
            assertTrue("$message: ${failure.message}", failure.message!!.contains(message.trim()))
        }
    }

    // endregion Malformed

    // region Helpers

    private fun rf64(id: String,
                     body: ByteArray): ByteArray {
        val ds64 = chunk("ds64", ByteBuffer.allocate(28).order(ByteOrder.LITTLE_ENDIAN)
                                           .putLong(4L + 36 + body.size).putLong(samples.size.toLong()).putLong(samples.size / 2L).putInt(0)
                                           .array())
        return header(id, 0xFFFFFFFFL) + ds64 + body
    }

    private fun ds64(riffSize: Long,
                     tableLength: Int = 0,
                     table: ByteArray = ByteArray(0)): ByteArray {
        val fields = ByteBuffer.allocate(28).order(ByteOrder.LITTLE_ENDIAN)
                               .putLong(riffSize).putLong(samples.size.toLong()).putLong(samples.size / 2L).putInt(tableLength)
                               .array()
        return chunk("ds64", fields + table)
    }

    private fun rf64Data(): ByteArray = ascii("data") + u32(0xFFFFFFFFL) + samples

    private fun header(id: String,
                       size: Long): ByteArray = ascii(id) + u32(size) + ascii("WAVE")

    private fun u32(value: Long): ByteArray = ByteBuffer.allocate(4).order(ByteOrder.LITTLE_ENDIAN).putInt(value.toInt()).array()

    private fun riffSize(bytes: ByteArray): Long = ByteBuffer.wrap(bytes, 4, 4).order(ByteOrder.LITTLE_ENDIAN).int.toLong() and 0xFFFFFFFFL

    private fun fixRiffSize(bytes: ByteArray) {
        ByteBuffer.wrap(bytes, 4, 4).order(ByteOrder.LITTLE_ENDIAN).putInt(bytes.size - 8)
    }

    // The whole chunk, header and pad byte included.
    private fun chunkOf(bytes: ByteArray,
                        fourCc: String): ByteArray {
        val chunk: RiffChunk = WavChunkReader(BinaryReader(ByteArrayChannel(bytes))).read().chunks.first { it.fourCc == fourCc }
        return bytes.copyOfRange(chunk.start.toInt(), chunk.end.toInt())
    }

    // endregion Helpers
}
