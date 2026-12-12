package com.prateekmahendrakar.metadatawiper.metadata.mpegaudio

import com.prateekmahendrakar.metadatawiper.metadata.FileFormat
import com.prateekmahendrakar.metadatawiper.metadata.io.ByteArrayChannel
import com.prateekmahendrakar.metadatawiper.metadata.io.FileSpan
import org.junit.Assert.assertEquals
import org.junit.Assert.assertThrows
import org.junit.Test

class AudioFrameWalkerTest {

    // region Methods

    @Test
    fun walksOnlyMp3AndAdts() {
        assertThrows(IllegalArgumentException::class.java) { AudioFrameWalker(ByteArrayChannel(ByteArray(0)), FileFormat.Flac) }
    }

    @Test
    fun rejectsASpanOutsideTheFile() {
        val audio = AudioFrames.mp3Stream(2)
        for ([start, end] in listOf(-1L to 10L, 20L to 10L, 0L to audio.size + 1L)) {
            assertThrows("$start..$end", IllegalArgumentException::class.java) { walk(audio, FileFormat.Mp3, start, end) }
        }
    }

    /*
     * An MPEG-2 frame isn't part of an MPEG-1 stream. The walk resynchronizes on a frame followed
     * by another, so the frame followed by "zz" goes into the gap too.
     */
    @Test
    fun countsFramesOfAnotherStreamAsAGap() {
        val before = AudioFrames.mp3Stream(2)
        val mpeg2 = AudioFrames.mp3().also { it[1] = 0xF3.toByte() }
        val stranded = AudioFrames.mp3() + "zz".toByteArray()
        val audio = before + mpeg2 + stranded + AudioFrames.mp3Stream(2)
        val gapStart = before.size.toLong()
        assertEquals(AudioFrameSpans(FileSpan(0, audio.size.toLong()), emptyList(), listOf(FileSpan(gapStart, gapStart + mpeg2.size + stranded.size)), null),
                     walk(audio, FileFormat.Mp3))
    }

    @Test
    fun countsAdtsFramesOfAnotherShapeAndOtherBytesAsGaps() {
        val before = AudioFrames.adtsStream(2)
        val otherRate = AudioFrames.adts().also { it[2] = 0x4C }
        val other = "abc".toByteArray()
        val audio = before + otherRate + other + AudioFrames.adtsStream(2)
        val gapStart = before.size.toLong()
        assertEquals(listOf(FileSpan(gapStart, gapStart + otherRate.size + other.size)), walk(audio, FileFormat.Aac).gaps)
    }

    // Each of these looks like a tag or a frame but doesn't fit in what's left, so it's trailing data.
    @Test
    fun leavesWhatDoesntFitAsTrailingData() {
        val audio = AudioFrames.mp3Stream(2)
        val tails = mapOf("an ID3v2 tag larger than the rest" to "ID3".toByteArray() + byteArrayOf(4, 0, 0, 0, 0, 0x10, 0) + ByteArray(20),
                          "an ID3v1 tag cut short" to "TAG".toByteArray() + ByteArray(20),
                          "a frame cut short after other bytes" to "xyz".toByteArray() + AudioFrames.mp3().copyOf(20))
        for ([name, tail] in tails) {
            val spans = walk(audio + tail, FileFormat.Mp3)
            assertEquals(name, FileSpan(0, audio.size.toLong()), spans.frames)
            assertEquals(name, FileSpan(audio.size.toLong(), audio.size.toLong() + tail.size), spans.trailing)
        }
    }

    private fun walk(bytes: ByteArray,
                     format: FileFormat,
                     start: Long = 0,
                     end: Long = bytes.size.toLong()): AudioFrameSpans = AudioFrameWalker(ByteArrayChannel(bytes), format).walk(start, end)

    // endregion Methods
}
