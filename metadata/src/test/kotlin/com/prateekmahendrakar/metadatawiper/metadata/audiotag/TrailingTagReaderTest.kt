package com.prateekmahendrakar.metadatawiper.metadata.audiotag

import com.prateekmahendrakar.metadatawiper.metadata.MalformedFileException
import com.prateekmahendrakar.metadatawiper.metadata.audiotag.TrailingTagBuilder.apeText
import com.prateekmahendrakar.metadatawiper.metadata.io.ByteArrayChannel
import com.prateekmahendrakar.metadatawiper.metadata.io.FileSpan
import com.prateekmahendrakar.metadatawiper.metadata.mpegaudio.AudioFrames
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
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
}
