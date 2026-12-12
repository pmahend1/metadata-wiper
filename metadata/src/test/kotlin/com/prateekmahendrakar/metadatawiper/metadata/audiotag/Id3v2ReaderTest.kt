package com.prateekmahendrakar.metadatawiper.metadata.audiotag

import com.prateekmahendrakar.metadatawiper.metadata.MalformedFileException
import com.prateekmahendrakar.metadatawiper.metadata.audiotag.Id3Builder.LATIN1
import com.prateekmahendrakar.metadatawiper.metadata.audiotag.Id3Builder.UTF16
import com.prateekmahendrakar.metadatawiper.metadata.audiotag.Id3Builder.UTF16BE
import com.prateekmahendrakar.metadatawiper.metadata.audiotag.Id3Builder.UTF8
import com.prateekmahendrakar.metadatawiper.metadata.audiotag.Id3Builder.frame
import com.prateekmahendrakar.metadatawiper.metadata.audiotag.Id3Builder.latin1
import com.prateekmahendrakar.metadatawiper.metadata.audiotag.Id3Builder.tag
import com.prateekmahendrakar.metadatawiper.metadata.audiotag.Id3Builder.terminated
import com.prateekmahendrakar.metadatawiper.metadata.audiotag.Id3Builder.textFrame
import com.prateekmahendrakar.metadatawiper.metadata.io.ByteArrayChannel
import com.prateekmahendrakar.metadatawiper.metadata.io.FileSpan
import com.prateekmahendrakar.metadatawiper.metadata.mpegaudio.AudioFrames
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertThrows
import org.junit.Assert.assertTrue
import org.junit.Test
import kotlin.random.Random

class Id3v2ReaderTest {

    @Test
    fun readsTextFramesInEachEncoding() {
        val bytes = tag(listOf(textFrame("TIT2", "Título", encoding = UTF8),
                               textFrame("TPE1", "Zoë", encoding = UTF16),
                               textFrame("TALB", "Ålbum", encoding = UTF16BE),
                               textFrame("TCOM", "Café", encoding = LATIN1)))
        val tag = read(bytes)

        assertFalse(tag.isDamaged)
        assertEquals(listOf("TIT2" to "Título", "TPE1" to "Zoë", "TALB" to "Ålbum", "TCOM" to "Café"),
                     tag.frames.map { it.id to it.value })
    }

    @Test
    fun joinsMultipleV24Values() {
        val payload = byteArrayOf(UTF8.toByte()) + terminated("Alice", UTF8) + terminated("Bob", UTF8)
        assertEquals("Alice; Bob", read(tag(listOf(frame("TPE1", payload)))).frames.single().value)
    }

    @Test
    fun readsDescribedAndSpecialFrames() {
        val cover = ByteArray(200_000) { 0x55 }
        val frames = listOf(frame("TXXX", byteArrayOf(UTF8.toByte()) + terminated("MusicBrainz Album Id", UTF8) + "abc-123".toByteArray()),
                            frame("WXXX", byteArrayOf(LATIN1.toByte()) + latin1("Shop") + "https://example.com".toByteArray()),
                            frame("WOAR", "https://example.org/artist".toByteArray()),
                            frame("COMM", byteArrayOf(UTF16.toByte()) + "eng".toByteArray() + terminated("Note", UTF16) + Id3Builder.encoded("Recorded at home", UTF16)),
                            frame("APIC", byteArrayOf(UTF8.toByte()) + latin1("image/jpeg") + 3 + terminated("Front", UTF8) + cover),
                            frame("GEOB", byteArrayOf(LATIN1.toByte()) + latin1("text/plain") + latin1("notes.txt") + latin1("Session notes") + "secret".toByteArray()),
                            frame("PRIV", latin1("WM/MediaClassPrimaryID") + ByteArray(16)),
                            frame("POPM", latin1("listener@example.com") + byteArrayOf(0xC4.toByte(), 0, 0, 0, 5)),
                            frame("UFID", latin1("http://musicbrainz.org") + "1234".toByteArray()),
                            frame("CHAP", latin1("chp0") + ByteArray(16)))
        val byId = read(tag(frames)).frames.associateBy { it.id }

        assertEquals(Id3Frame("TXXX", 29, "MusicBrainz Album Id", "abc-123"), byId["TXXX"])
        assertEquals("Shop" to "https://example.com", byId["WXXX"]!!.description to byId["WXXX"]!!.value)
        assertEquals("https://example.org/artist", byId["WOAR"]!!.value)
        assertEquals("Note" to "Recorded at home", byId["COMM"]!!.description to byId["COMM"]!!.value)
        assertEquals(Id3Frame("APIC", 200_019L, description = "Front", pictureType = 3), byId["APIC"])
        assertEquals("Session notes" to "notes.txt", byId["GEOB"]!!.description to byId["GEOB"]!!.value)
        assertEquals("WM/MediaClassPrimaryID", byId["PRIV"]!!.description)
        assertEquals("listener@example.com", byId["POPM"]!!.value)
        assertEquals("http://musicbrainz.org", byId["UFID"]!!.description)
        assertEquals("chp0", byId["CHAP"]!!.description)
    }

    @Test
    fun mapsV22FrameIdsToTheirV23Equivalents() {
        val frames = listOf(textFrame("TP1", "Artist", majorVersion = 2),
                            frame("PIC", byteArrayOf(LATIN1.toByte()) + "JPG".toByteArray() + 0 + latin1("Cover") + ByteArray(10), majorVersion = 2),
                            frame("COM", byteArrayOf(LATIN1.toByte()) + "eng".toByteArray() + latin1("") + "Hello".toByteArray(), majorVersion = 2))
        val tag = read(tag(frames, majorVersion = 2))

        assertEquals(2, tag.majorVersion)
        assertEquals(listOf("TPE1", "APIC", "COMM"), tag.frames.map { it.id })
        assertEquals("Artist", tag.frames[0].value)
        assertEquals(Id3Frame("APIC", 21, description = "Cover", pictureType = 0), tag.frames[1])
        assertEquals("Hello", tag.frames[2].value)
    }

    @Test
    fun reversesTagWideUnsynchronisation() {
        // 0xFF bytes in the sizes and payload are what unsynchronisation exists for.
        val payload = byteArrayOf(LATIN1.toByte()) + "ÿÿ title".toByteArray(Charsets.ISO_8859_1)
        val frames = listOf(frame("TIT2", payload, majorVersion = 3), frame("PRIV", latin1("owner") + ByteArray(250) { 0xFF.toByte() }, majorVersion = 3))
        val tag = read(tag(frames, majorVersion = 3, unsynchronise = true))

        assertFalse(tag.isDamaged)
        assertEquals(listOf("TIT2" to "ÿÿ title", "PRIV" to null), tag.frames.map { it.id to it.value })
        assertEquals(256L, tag.frames[1].size)
    }

    @Test
    fun readsV24FrameFlags() {
        val text = byteArrayOf(LATIN1.toByte()) + "ÿ name".toByteArray(Charsets.ISO_8859_1)
        val unsynchronised = byteArrayOf(LATIN1.toByte(), 0xFF.toByte(), 0x00) + " name".toByteArray()
        val frames = listOf(frame("TPE1", Id3Builder.synchsafe(text.size.toLong()) + unsynchronised, flags = 0x0003),
                            frame("TPE2", byteArrayOf(0x07) + byteArrayOf(UTF8.toByte()) + "Grouped".toByteArray(), flags = 0x0040),
                            frame("TPE3", byteArrayOf(0x78, 0x9C.toByte(), 0x01), flags = 0x0008))
        val tag = read(tag(frames))

        assertEquals("ÿ name", tag.frames[0].value)
        assertEquals("Grouped", tag.frames[1].value)
        assertNull(tag.frames[2].value)
    }

    // Compressed and encrypted frames can't be read; a grouping byte is skipped.
    @Test
    fun readsV23FrameFlagsAndV24Encryption() {
        val v23 = tag(listOf(frame("TPE1", ByteArray(4) + byteArrayOf(0x78, 1), majorVersion = 3, flags = 0x0080),
                             frame("TPE2", byteArrayOf(1, 0x78), majorVersion = 3, flags = 0x0040),
                             frame("TPE3", byteArrayOf(7, LATIN1.toByte()) + "Grouped".toByteArray(), majorVersion = 3, flags = 0x0020)),
                      majorVersion = 3)
        val v24 = tag(listOf(frame("TPE1", byteArrayOf(1, 2, 3), flags = 0x0004)))

        assertEquals(listOf(null, null, "Grouped"), read(v23).frames.map { it.value })
        assertNull(read(v24).frames.single().value)
    }

    @Test
    fun leavesEmptyTextAndUnknownEncodingsWithoutAValue() {
        val bytes = tag(listOf(frame("TIT2", ByteArray(0)), frame("TPE1", byteArrayOf(9) + "x".toByteArray())))
        assertEquals(listOf(null, null), read(bytes).frames.map { it.value })
    }

    @Test
    fun skipsExtendedHeaders() {
        val v23 = tag(listOf(textFrame("TIT2", "Three", majorVersion = 3)), majorVersion = 3, extendedHeader = Id3Builder.u32(6) + ByteArray(6))
        val v24 = tag(listOf(textFrame("TIT2", "Four")), extendedHeader = Id3Builder.synchsafe(6) + byteArrayOf(1, 0))

        assertEquals("Three", read(v23).frames.single().value)
        assertEquals("Four", read(v24).frames.single().value)
    }

    @Test
    fun includesTheFooterAndPaddingInTheSpan() {
        val bytes = tag(listOf(textFrame("TIT2", "Title")), flags = Id3Builder.FLAG_FOOTER, padding = 100)
        val tag = read(bytes + AudioFrames.mp3Stream(2))

        assertEquals(FileSpan(0, bytes.size.toLong()), tag.span)
        assertEquals("3DI", String(bytes, bytes.size - 10, 3, Charsets.US_ASCII))
        assertFalse(tag.isDamaged)
    }

    // A synchsafe reading of 0x00000100 is 128; the plain reading, 256, is the right one.
    @Test
    fun fallsBackToPlainV24FrameSizesLikeITunesWrote() {
        val long = "x".repeat(255)
        val frames = listOf(frame("TIT2", byteArrayOf(LATIN1.toByte()) + long.toByteArray(), plainSize = true),
                            frame("TPE1", byteArrayOf(LATIN1.toByte()) + "Artist".toByteArray(), plainSize = true))
        val tag = read(tag(frames))

        assertFalse(tag.isDamaged)
        assertEquals(listOf(long, "Artist"), tag.frames.map { it.value })
    }

    @Test
    fun reportsDamagedTagsWithTheFramesReadSoFar() {
        val good = textFrame("TIT2", "Title")
        val badId = tag(listOf(good, "tit2".toByteArray() + ByteArray(6)))
        val pastTheEnd = tag(listOf(good)).let { bytes ->
            bytes + Id3Builder.ascii("TPE1") + Id3Builder.synchsafe(1000) + ByteArray(2)
        }.let { appended ->
            // Grow the declared tag size so the bad frame is inside it.
            appended.copyOf().also { Id3Builder.synchsafe(appended.size - 10L).copyInto(it, 6) }
        }

        for (bytes in listOf(badId, pastTheEnd)) {
            val tag = read(bytes)
            assertTrue(tag.isDamaged)
            assertEquals(listOf("TIT2"), tag.frames.map { it.id })
            assertEquals(bytes.size.toLong(), tag.span.end)
            assertNull(Id3v2Reader(ByteArrayChannel(bytes)).rewrite(0) { _, _, payload -> payload() })
        }
    }

    @Test
    fun treatsUnreadableTagsAsDamagedButStillFindsThem() {
        val compressedV22 = tag(listOf(textFrame("TT2", "x", majorVersion = 2)), majorVersion = 2, flags = 0x40)
        val unknownFlags = tag(listOf(textFrame("TIT2", "x")), flags = 0x01)
        val badExtendedHeader = tag(listOf(textFrame("TIT2", "x")), extendedHeader = Id3Builder.synchsafe(2) + ByteArray(2))
        val shortExtendedHeader = tag(emptyList(), extendedHeader = ByteArray(2))
        val unsafeExtendedHeaderSize = tag(listOf(textFrame("TIT2", "x")), extendedHeader = byteArrayOf(0x80.toByte(), 0, 0, 6) + ByteArray(2))
        val extendedHeaderPastTheTag = tag(listOf(textFrame("TIT2", "x", majorVersion = 3)), majorVersion = 3, extendedHeader = Id3Builder.u32(1000) + ByteArray(6))
        // Reversing tag-wide unsynchronisation needs the whole tag in memory, so past 16 MB it isn't read.
        val hugeUnsynchronised = Id3Builder.ascii("ID3") + byteArrayOf(3, 0, Id3Builder.FLAG_UNSYNCHRONISATION.toByte()) +
                                 Id3Builder.synchsafe(16L * 1024 * 1024 + 1) + ByteArray(16 * 1024 * 1024 + 1)

        for (bytes in listOf(compressedV22, unknownFlags, badExtendedHeader, shortExtendedHeader, unsafeExtendedHeaderSize, extendedHeaderPastTheTag, hugeUnsynchronised)) {
            val tag = read(bytes)
            assertTrue(tag.isDamaged)
            assertEquals(FileSpan(0, bytes.size.toLong()), tag.span)
            assertNull(Id3v2Reader(ByteArrayChannel(bytes)).rewrite(0) { _, _, payload -> payload() })
        }
    }

    // In v2.4 the tag's flag means every frame is unsynchronised on its own, so frames are reversed one by one.
    @Test
    fun readsV24TagsUnsynchronisedFrameByFrame() {
        val frame = read(tag(listOf(textFrame("TPE1", "Alice")), unsynchronise = true)).frames.single()
        assertEquals("Alice", frame.value)
        assertFalse(frame.isPlain)
    }

    @Test
    fun leavesAFrameShorterThanItsDataLengthUnread() {
        val frame = read(tag(listOf(frame("TPE1", byteArrayOf(1, 2), flags = 0x0001)))).frames.single()
        assertNull(frame.value)
        assertEquals(2L, frame.size)
    }

    @Test
    fun stopsAfterTheMostFramesItReads() {
        val tag = read(tag(List(Id3v2Reader.MAX_FRAMES + 1) { textFrame("TPE1", "a") }))
        assertTrue(tag.isDamaged)
        assertEquals(Id3v2Reader.MAX_FRAMES, tag.frames.size)
    }

    @Test
    fun findsNoHeaderBeforeTheFile() {
        assertNull(Id3v2Reader(ByteArrayChannel(tag(emptyList()))).headerAt(-1))
    }

    @Test
    fun rejectsInvalidHeaders() {
        val valid = tag(listOf(textFrame("TIT2", "x")))
        val cases = mapOf("not synchsafe" to valid.copyOf().also { it[9] = 0x80.toByte() },
                          "version 5" to valid.copyOf().also { it[3] = 5 },
                          "revision 0xFF" to valid.copyOf().also { it[4] = 0xFF.toByte() },
                          "no signature" to valid.copyOf().also { it[0] = 'X'.code.toByte() })

        for ([name, bytes] in cases) {
            assertNull(name, Id3v2Reader(ByteArrayChannel(bytes)).headerAt(0))
            assertThrows(name, MalformedFileException::class.java) { read(bytes) }
        }
    }

    @Test
    fun findsStackedLeadingTags() {
        val first = tag(listOf(textFrame("TIT2", "One")))
        val second = tag(listOf(textFrame("TIT2", "Two", majorVersion = 3)), majorVersion = 3)
        val bytes = first + second + AudioFrames.mp3Stream(2)

        assertEquals(listOf(FileSpan(0, first.size.toLong()), FileSpan(first.size.toLong(), (first.size + second.size).toLong())),
                     Id3v2Reader(ByteArrayChannel(bytes)).leadingTagSpans())
    }

    @Test
    fun stopsAfterEightLeadingTags() {
        val one = tag(listOf(textFrame("TIT2", "x")))
        val bytes = (0 until 9).fold(ByteArray(0)) { all, _ -> all + one }

        assertEquals(Id3v2Reader.MAX_LEADING_TAGS, Id3v2Reader(ByteArrayChannel(bytes)).leadingTagSpans().size)
    }

    @Test
    fun rejectsALeadingTagThatRunsPastTheEnd() {
        val bytes = tag(listOf(textFrame("TIT2", "Title")))
        assertThrows(MalformedFileException::class.java) { Id3v2Reader(ByteArrayChannel(bytes.copyOf(bytes.size - 1))).leadingTagSpans() }
        assertTrue(Id3v2Reader(ByteArrayChannel(AudioFrames.mp3Stream(2))).leadingTagSpans().isEmpty())
    }

    @Test
    fun survivesTruncatedAndCorruptedTags() {
        val random = Random(7)
        val frames = listOf(textFrame("TIT2", "Title"),
                            frame("COMM", byteArrayOf(UTF16.toByte()) + "eng".toByteArray() + terminated("d", UTF16) + Id3Builder.encoded("text", UTF16)),
                            frame("APIC", byteArrayOf(UTF8.toByte()) + latin1("image/png") + 3 + terminated("", UTF8) + ByteArray(300)))
        val originals = listOf(tag(frames),
                               tag(frames.map { it }, majorVersion = 3, unsynchronise = true),
                               tag(listOf(textFrame("TT2", "x", majorVersion = 2)), majorVersion = 2))

        repeat(2_000) {
            val original = originals.random(random)
            val bytes = original.copyOf(random.nextInt(0, original.size + 1))
            repeat(random.nextInt(0, 4)) {
                if (bytes.isNotEmpty()) {
                    bytes[random.nextInt(bytes.size)] = random.nextInt(256).toByte()
                }
            }
            try {
                read(bytes)
            } catch (_: MalformedFileException) {
                // Expected for a header or a size that no longer fits.
            }
        }
    }

    private fun read(bytes: ByteArray): Id3Tag = Id3v2Reader(ByteArrayChannel(bytes)).read(0)
}
