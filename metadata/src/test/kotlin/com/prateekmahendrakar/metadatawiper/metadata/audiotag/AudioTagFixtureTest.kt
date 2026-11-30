package com.prateekmahendrakar.metadatawiper.metadata.audiotag

import com.prateekmahendrakar.metadatawiper.metadata.mpegaudio.AdtsFrameHeader
import com.prateekmahendrakar.metadatawiper.metadata.mpegaudio.MpegAudioFrameHeader
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.File
import java.nio.ByteBuffer
import java.nio.channels.FileChannel

// The tag readers against what ffmpeg writes (scripts/generate-audio-fixtures.ps1), not just against the test builders.
class AudioTagFixtureTest {

    @Test
    fun readsTheId3v24TagCoverArtAndId3v1OfAnMp3() {
        FileChannel.open(fixture("mp3-id3v24.mp3").toPath()).use { channel ->
            val span = Id3v2Reader(channel).leadingTagSpans().single()
            val tag = Id3v2Reader(channel).read(span.start)
            val byId = tag.frames.associateBy { it.id }

            assertEquals(4, tag.majorVersion)
            assertFalse(tag.isDamaged)
            assertEquals(setOf("TIT2", "TPE1", "TALB", "TDRC", "COMM", "TENC", "APIC"), byId.keys)
            assertEquals("Alice Example", byId.getValue("TPE1").value)
            assertEquals("Recorded at 12 Example Street", byId.getValue("COMM").value)
            assertEquals(0, byId.getValue("APIC").pictureType)

            val trailing = TrailingTagReader(channel).read(span.end).single()
            assertEquals(TrailingTagKind.Id3v1, trailing.kind)
            assertEquals(TagField("TPE1", "Alice Example"), trailing.fields.single { it.key == "TPE1" })
            assertEquals(channel.size(), trailing.span.end)
            assertNotNull(MpegAudioFrameHeader.parse(bytesAt(channel, span.end, MpegAudioFrameHeader.SIZE)))
        }
    }

    @Test
    fun readsAnId3v23Tag() {
        FileChannel.open(fixture("mp3-id3v23.mp3").toPath()).use { channel ->
            val tag = Id3v2Reader(channel).read(0)

            assertEquals(3, tag.majorVersion)
            assertEquals("2026", tag.frames.single { it.id == "TYER" }.value)
            assertTrue(TrailingTagReader(channel).read(Id3v2Reader(channel).leadingTagSpans().single().end).isEmpty())
        }
    }

    @Test
    fun readsTheId3AndApeTagsAroundAnAdtsStream() {
        FileChannel.open(fixture("aac-adts.aac").toPath()).use { channel ->
            val span = Id3v2Reader(channel).leadingTagSpans().single()
            val trailing = TrailingTagReader(channel).read(span.end).single()

            assertNotNull(AdtsFrameHeader.parse(bytesAt(channel, span.end, AdtsFrameHeader.SIZE)))
            assertEquals(TrailingTagKind.Ape, trailing.kind)
            assertFalse(trailing.isDamaged)
            // ffmpeg names APE items after ID3v2 frames rather than APE's usual "Artist".
            assertEquals(TagField("TPE1", "Alice Example"), trailing.fields.single { it.key == "TPE1" })
        }
    }

    private fun bytesAt(channel: FileChannel,
                        position: Long,
                        count: Int): ByteArray {
        val buffer = ByteBuffer.allocate(count)
        channel.read(buffer, position)
        return buffer.array()
    }

    private fun fixture(name: String): File = File(javaClass.getResource("/fixtures/$name")!!.toURI())
}
