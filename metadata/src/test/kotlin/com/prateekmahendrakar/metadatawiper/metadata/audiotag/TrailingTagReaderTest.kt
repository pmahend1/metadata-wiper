package com.prateekmahendrakar.metadatawiper.metadata.audiotag

import com.prateekmahendrakar.metadatawiper.metadata.MalformedFileException
import com.prateekmahendrakar.metadatawiper.metadata.audiotag.TrailingTagBuilder.apeText
import com.prateekmahendrakar.metadatawiper.metadata.io.ByteArrayChannel
import com.prateekmahendrakar.metadatawiper.metadata.io.FileSpan
import com.prateekmahendrakar.metadatawiper.metadata.mpegaudio.AudioFrames
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertThrows
import org.junit.Assert.assertTrue
import org.junit.Test
import kotlin.random.Random

class TrailingTagReaderTest {

    private val audio = AudioFrames.mp3Stream(3)

    @Test
    fun readsId3v1AndId3v11() {
        val v1 = TrailingTagBuilder.id3v1(title = "Song", artist = "Alice", album = "Demos", year = "2026", comment = "Recorded at home", genre = 17)
        val v11 = TrailingTagBuilder.id3v1(title = "Song", comment = "Short", track = 7)

        val first = read(audio + v1).single()
        assertEquals(TrailingTagKind.Id3v1, first.kind)
        assertEquals(FileSpan(audio.size.toLong(), (audio.size + 128).toLong()), first.span)
        assertEquals(listOf(TagField("TIT2", "Song"), TagField("TPE1", "Alice"), TagField("TALB", "Demos"),
                            TagField("TYER", "2026"), TagField("COMM", "Recorded at home"), TagField("TCON", "17")),
                     first.fields)
        assertEquals(listOf(TagField("TIT2", "Song"), TagField("COMM", "Short"), TagField("TRCK", "7")), read(audio + v11).single().fields)
    }

    @Test
    fun readsAnEnhancedTagInFrontOfId3v1() {
        val enhanced = TrailingTagBuilder.enhancedTag(title = "A much longer song title", artist = "Alice Example", genre = "Field recording")
        val tags = read(audio + enhanced + TrailingTagBuilder.id3v1(title = "A much longer"))

        assertEquals(listOf(TrailingTagKind.Id3v1, TrailingTagKind.EnhancedTag), tags.map { it.kind })
        assertEquals(listOf(TagField("TIT2", "A much longer song title"), TagField("TPE1", "Alice Example"), TagField("TCON", "Field recording")),
                     tags[1].fields)
        assertEquals(audio.size.toLong(), tags[1].span.start)
    }

    @Test
    fun ignoresAnEnhancedTagWithoutId3v1() {
        val bytes = audio + TrailingTagBuilder.enhancedTag(title = "Orphan")
        assertTrue(read(bytes).isEmpty())
    }

    @Test
    fun readsApeV2WithAHeaderAndBinaryItems() {
        val ape = TrailingTagBuilder.ape(listOf(apeText("Artist", "Alice"),
                                                apeText("Artist", "Alice\u0000Bob").copy(first = "Composer"),
                                                Triple("Cover Art (Front)", ByteArray(5_000), TrailingTagBuilder.APE_ITEM_BINARY)))
        val tag = read(audio + ape).single()

        assertEquals(TrailingTagKind.Ape, tag.kind)
        assertEquals(FileSpan(audio.size.toLong(), (audio.size + ape.size).toLong()), tag.span)
        assertEquals(listOf(TagField("Artist", "Alice"), TagField("Composer", "Alice; Bob"), TagField("Cover Art (Front)", null)), tag.fields)
        assertFalse(tag.isDamaged)
    }

    @Test
    fun readsApeV1() {
        val ape = TrailingTagBuilder.ape(listOf(apeText("Title", "Old")), version = 1000)
        val tag = read(audio + ape).single()

        assertEquals(FileSpan(audio.size.toLong(), (audio.size + ape.size).toLong()), tag.span)
        assertEquals(listOf(TagField("Title", "Old")), tag.fields)
    }

    @Test
    fun readsLyrics3Tags() {
        val v1 = read(audio + TrailingTagBuilder.lyrics3v1("[00:01]La la") + TrailingTagBuilder.id3v1(title = "x"))
        val v2Bytes = TrailingTagBuilder.lyrics3v2(listOf("IND" to "11", "LYR" to "La la", "EAR" to "Alice", "AUT" to "Bob", "IMG" to "cover.jpg||"))
        val v2 = read(audio + v2Bytes)

        assertEquals(listOf(TrailingTagKind.Id3v1, TrailingTagKind.Lyrics3v1), v1.map { it.kind })
        assertEquals(listOf(TagField("USLT", "[00:01]La la")), v1[1].fields)
        assertEquals(audio.size.toLong(), v1[1].span.start)
        assertEquals(FileSpan(audio.size.toLong(), (audio.size + v2Bytes.size).toLong()), v2.single().span)
        assertEquals(listOf(TagField("USLT", "La la"), TagField("TPE1", "Alice"), TagField("TEXT", "Bob"), TagField("IMG", "cover.jpg||")),
                     v2.single().fields)
    }

    @Test
    fun readsAnAppendedId3v2TagByItsFooter() {
        val id3 = Id3Builder.tag(listOf(Id3Builder.textFrame("TPE1", "Alice")), flags = Id3Builder.FLAG_FOOTER)
        val tag = read(audio + id3).single()

        assertEquals(TrailingTagKind.Id3v2, tag.kind)
        assertEquals(FileSpan(audio.size.toLong(), (audio.size + id3.size).toLong()), tag.span)
        assertEquals("Alice", tag.id3Tag!!.frames.single().value)
    }

    @Test
    fun peelsTagsInTheOrderTaggersWriteThem() {
        val ape = TrailingTagBuilder.ape(listOf(apeText("Artist", "Alice")))
        val lyrics = TrailingTagBuilder.lyrics3v2(listOf("LYR" to "La la"))
        val id3v1 = TrailingTagBuilder.id3v1(title = "Song")
        val tags = read(audio + ape + lyrics + id3v1)

        assertEquals(listOf(TrailingTagKind.Id3v1, TrailingTagKind.Lyrics3v2, TrailingTagKind.Ape), tags.map { it.kind })
        assertEquals(audio.size.toLong(), tags.last().span.start)
    }

    @Test
    fun neverReachesBeforeTheAudioStart() {
        val id3v1 = TrailingTagBuilder.id3v1(title = "Song")

        assertTrue(TrailingTagReader(ByteArrayChannel(id3v1)).read(audioStart = 1).isEmpty())
        assertEquals(1, TrailingTagReader(ByteArrayChannel(id3v1)).read(audioStart = 0).size)
    }

    @Test
    fun findsNothingAfterPlainAudio() {
        assertTrue(read(audio).isEmpty())
        assertTrue(read(ByteArray(0)).isEmpty())
    }

    @Test
    fun marksAnApeTagWithABrokenItemAsDamaged() {
        val ape = TrailingTagBuilder.ape(listOf(apeText("Artist", "Alice"), apeText("Title", "Song")))
        // Corrupt the second item's key so it holds a control character.
        val broken = ape.copyOf().also { it[32 + 8 + 7 + 5 + 8] = 0x01 }
        val tag = read(audio + broken).single()

        assertTrue(tag.isDamaged)
        assertEquals(listOf(TagField("Artist", "Alice")), tag.fields)
        assertEquals(audio.size.toLong(), tag.span.start)
    }

    // Each of these ends like a tag but isn't a whole one, so the bytes are left to whatever reads the audio.
    @Test
    fun ignoresTagsThatDontHoldTogether() {
        val lyricsTooShort = ascii("LYRICSBEGIN") + ascii("000005LYRICS200")
        val lyricsWithoutBegin = TrailingTagBuilder.lyrics3v2(listOf("LYR" to "La la")).also { it[0] = 'X'.code.toByte() }
        val id3 = Id3Builder.tag(listOf(Id3Builder.textFrame("TPE1", "Alice")), flags = Id3Builder.FLAG_FOOTER, padding = 20)
        val id3WithoutHeader = id3.copyOf().also { it[0] = 'X'.code.toByte() }
        val id3EndingEarly = id3.copyOf().also { Id3Builder.synchsafe(id3.size - 30L).copyInto(it, 6) }
        val cases = mapOf("Lyrics3 v2 too short" to lyricsTooShort,
                          "Lyrics3 v2 without LYRICSBEGIN" to lyricsWithoutBegin,
                          "Lyrics3 v1 without LYRICSBEGIN" to ascii("La la LYRICSEND"),
                          "ID3v2 footer without its header" to id3WithoutHeader,
                          "ID3v2 header ending before the footer" to id3EndingEarly)
        for ([name, tail] in cases) {
            assertEquals(name, emptyList<TrailingTag>(), read(audio + tail))
        }
    }

    @Test
    fun ignoresTagsThatStartBeforeTheAudioEnds() {
        val ape = TrailingTagBuilder.ape(listOf(apeText("Artist", "Alice")))
        val id3 = Id3Builder.tag(listOf(Id3Builder.textFrame("TPE1", "Alice")), flags = Id3Builder.FLAG_FOOTER)
        for (tag in listOf(ape, id3)) {
            assertTrue(TrailingTagReader(ByteArrayChannel(tag)).read(audioStart = 1).isEmpty())
        }
    }

    @Test
    fun marksTagsWithFewerFieldsThanTheyDeclareAsDamaged() {
        val ape = TrailingTagBuilder.ape(listOf(apeText("Artist", "Alice")), version = 1000).also { it[it.size - 16] = 3 }
        val lyricsBody = ascii("LYRICSBEGIN") + ascii("LYR00005La la") + ascii("AB")
        val lyrics = lyricsBody + ascii("%06d".format(lyricsBody.size)) + ascii("LYRICS200")
        for (tail in listOf(ape, lyrics)) {
            val tag = read(audio + tail).single()
            assertTrue(tag.isDamaged)
            assertEquals(1, tag.fields.size)
        }
    }

    // The footer's flags are at byte 20 of its last 32, its size at byte 12, both little-endian.
    @Test
    fun ignoresApeFootersThatDontHoldTogether() {
        val ape = TrailingTagBuilder.ape(listOf(apeText("Artist", "Alice")), withHeader = false)
        val withHeader = TrailingTagBuilder.ape(listOf(apeText("Artist", "Alice")))
        val cases = mapOf("a header where the footer goes" to ape.copyOf().also { it[it.size - 32 + 23] = 0x20 },
                          "smaller than its footer" to ape.copyOf().also { it[it.size - 32 + 12] = 16 },
                          "larger than the file" to ape.copyOf().also { it[it.size - 32 + 14] = 0x7F },
                          "a header without its signature" to withHeader.copyOf().also { it[0] = 'X'.code.toByte() })
        for ([name, tail] in cases) {
            assertEquals(name, emptyList<TrailingTag>(), read(audio + tail))
        }
    }

    @Test
    fun marksApeItemsWithBadKeysAsDamaged() {
        for (key in listOf("A", "K".repeat(300))) {
            val tag = read(audio + TrailingTagBuilder.ape(listOf(apeText("Artist", "Alice"), apeText(key, "value")))).single()
            assertTrue(key, tag.isDamaged)
            assertEquals(key, listOf(TagField("Artist", "Alice")), tag.fields)
        }
    }

    @Test
    fun joinsApeValuesAndDropsEmptyOnes() {
        val ape = TrailingTagBuilder.ape(listOf(apeText("Artist", "Alice\u0000\u0000Bob"), apeText("Title", "")))
        assertEquals(listOf(TagField("Artist", "Alice; Bob"), TagField("Title", null)), read(audio + ape).single().fields)
    }

    @Test
    fun readsLyricsFieldsWithoutText() {
        assertEquals(emptyList<TagField>(), read(audio + TrailingTagBuilder.lyrics3v1("")).single().fields)
        assertEquals(listOf(TagField("USLT", null)), read(audio + TrailingTagBuilder.lyrics3v2(listOf("LYR" to "   "))).single().fields)
    }

    @Test
    fun marksLyricsFieldsWithBadHeadersAsDamaged() {
        for (field in listOf("lyr00005La la", "LYR0000xLa la", "LYR0000 La la")) {
            val body = ascii("LYRICSBEGIN") + ascii("EAR00005Alice") + ascii(field)
            val tag = read(audio + body + ascii("%06d".format(body.size)) + ascii("LYRICS200")).single()
            assertTrue(field, tag.isDamaged)
            assertEquals(field, listOf(TagField("TPE1", "Alice")), tag.fields)
        }
    }

    @Test
    fun ignoresLyricsLongerThanTheFile() {
        assertEquals(emptyList<TrailingTag>(), read(audio + ascii("LYRICSBEGIN") + ascii("999999LYRICS200")))
    }

    @Test
    fun stopsAfterTheMostTagsItReads() {
        val tags = (0..TrailingTagReader.MAX_TAGS).fold(audio) { all, _ -> all + TrailingTagBuilder.lyrics3v1("La") }
        assertEquals(TrailingTagReader.MAX_TAGS, read(tags).size)
    }

    @Test
    fun rejectsAnAudioStartOutsideTheFile() {
        for (audioStart in listOf(-1L, audio.size + 1L)) {
            assertThrows(IllegalArgumentException::class.java) { TrailingTagReader(ByteArrayChannel(audio)).read(audioStart) }
        }
    }

    @Test
    fun neverThrowsOnCorruptedTails() {
        val random = Random(11)
        val tail = TrailingTagBuilder.ape(listOf(apeText("Artist", "Alice"))) +
                   TrailingTagBuilder.lyrics3v2(listOf("LYR" to "La la")) +
                   TrailingTagBuilder.id3v1(title = "Song")
        repeat(3_000) {
            val bytes = audio + tail
            repeat(random.nextInt(1, 5)) {
                val index = audio.size + random.nextInt(tail.size)
                bytes[index] = random.nextInt(256).toByte()
            }
            try {
                read(bytes.copyOf(random.nextInt(bytes.size - 200, bytes.size + 1)))
            } catch (e: MalformedFileException) {
                throw AssertionError("Trailing tags are optional, so damage must not fail the file", e)
            }
        }
    }

    private fun read(bytes: ByteArray): List<TrailingTag> = TrailingTagReader(ByteArrayChannel(bytes)).read()

    private fun ascii(text: String): ByteArray = text.toByteArray(Charsets.ISO_8859_1)
}
