package com.prateekmahendrakar.metadatawiper.verify

import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import com.prateekmahendrakar.metadatawiper.MediaFixtures
import com.prateekmahendrakar.metadatawiper.metadata.FileFormat
import com.prateekmahendrakar.metadatawiper.metadata.FormatHandler
import com.prateekmahendrakar.metadatawiper.metadata.StripOptions
import com.prateekmahendrakar.metadatawiper.metadata.amr.AmrHandler
import com.prateekmahendrakar.metadatawiper.metadata.avi.AviHandler
import com.prateekmahendrakar.metadatawiper.metadata.flac.FlacHandler
import com.prateekmahendrakar.metadatawiper.metadata.matroska.MatroskaHandler
import com.prateekmahendrakar.metadatawiper.metadata.movie.IsoMediaHandler
import com.prateekmahendrakar.metadatawiper.metadata.mpegaudio.MpegAudioHandler
import com.prateekmahendrakar.metadatawiper.metadata.ogg.OggHandler
import com.prateekmahendrakar.metadatawiper.metadata.wav.WavHandler
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import java.io.File
import java.nio.channels.FileChannel

@RunWith(AndroidJUnit4::class)
class MediaDecodeVerifierTest {

    // region State

    private val verifier = MediaDecodeVerifier()
    private val cacheDir = InstrumentationRegistry.getInstrumentation().targetContext.cacheDir

    // endregion State

    // region Methods

    @Test
    fun passesStrippedFixtures() {
        assertEquals(DecodeCheck.Passed, verifyStripped("mp4-android.mp4", FileFormat.Mp4))
        assertEquals(DecodeCheck.Passed, verifyStripped("mp4-rotated.mp4", FileFormat.Mp4))
        assertEquals(DecodeCheck.Passed, verifyStripped("mp4-fragmented.mp4", FileFormat.Mp4))
        assertEquals(DecodeCheck.Passed, verifyStripped("mov-apple.mov", FileFormat.QuickTime))
        assertEquals(DecodeCheck.Passed, verifyStripped("mov-pcm.mov", FileFormat.QuickTime))
        assertEquals(DecodeCheck.Passed, verifyStripped("3gp-metadata.3gp", FileFormat.ThreeGpp))
        assertEquals(DecodeCheck.Passed, verifyStripped("mkv-tags.mkv", MatroskaHandler(FileFormat.Matroska)))
        assertEquals(DecodeCheck.Passed, verifyStripped("webm-browser.webm", MatroskaHandler(FileFormat.WebM)))
    }

    @Test
    fun passesStrippedAudioFixtures() {
        for (options in listOf(StripOptions(), StripOptions(keepMediaInfo = false))) {
            assertEquals(DecodeCheck.Passed, verifyStripped("mp3-id3v24.mp3", MpegAudioHandler(FileFormat.Mp3), options))
            assertEquals(DecodeCheck.Passed, verifyStripped("aac-adts.aac", MpegAudioHandler(FileFormat.Aac), options))
            assertEquals(DecodeCheck.Passed, verifyStripped("m4a-recorder.m4a", IsoMediaHandler(FileFormat.M4a), options))
            assertEquals(DecodeCheck.Passed, verifyStripped("m4a-isom.m4a", IsoMediaHandler(FileFormat.Mp4), options))
            assertEquals(DecodeCheck.Passed, verifyStripped("flac-tags.flac", FlacHandler(), options))
            assertEquals(DecodeCheck.Passed, verifyStripped("ogg-vorbis.ogg", OggHandler(FileFormat.Ogg), options))
            assertEquals(DecodeCheck.Passed, verifyStripped("opus-voice.opus", OggHandler(FileFormat.Opus), options))
            assertEquals(DecodeCheck.Passed, verifyStripped("wav-bwf.wav", WavHandler(), options))
        }
    }

    // Android ignores padding bits and reads "MWLEAK" after AMR-WB frames as more frames, so the original seems longer.
    @Test
    fun passesAmrWithTrailingDataThePlatformReadsAsFrames() {
        val trailing = "MWLEAK trailing data".toByteArray()
        val narrowband = "#!AMR\n".toByteArray() + frames(count = 250, header = 0x3C, size = 32) + trailing
        val wideband = "#!AMR-WB\n".toByteArray() + frames(count = 250, header = 0x44, size = 61) + trailing
        assertEquals(DecodeCheck.Passed, verifyStripped(wideband, "call.awb", AmrHandler(FileFormat.AmrWb)))
        // The platform can't open this narrowband original at all, so there's nothing to compare against.
        assertNotEquals(DecodeCheck.Failed, verifyStripped(narrowband, "call.amr", AmrHandler(FileFormat.Amr)))
    }

    // Most devices can't demux AVI, so only a failure would be wrong.
    @Test
    fun passesOrSkipsAStrippedAvi() {
        val check = verifyStripped("avi-info.avi", AviHandler())
        assertTrue("$check", check == DecodeCheck.Passed || check == DecodeCheck.Skipped)
    }

    @Test
    fun failsATruncatedCopy() {
        assertEquals(DecodeCheck.Failed, verifyDamaged { it.writeBytes(it.readBytes().copyOf(it.length().toInt() / 2)) })
    }

    @Test
    fun failsACopyWithItsHeaderZeroed() {
        assertEquals(DecodeCheck.Failed, verifyDamaged { it.writeBytes(ByteArray(it.length().toInt())) })
    }

    @Test
    fun skipsWhenThePlatformCannotDemuxTheOriginal() {
        val original = File.createTempFile("original", ".bin", cacheDir)
        val cleaned = File.createTempFile("cleaned", ".bin", cacheDir)
        try {
            original.writeBytes(ByteArray(1024) { it.toByte() })
            cleaned.writeBytes(ByteArray(1024) { it.toByte() })
            assertEquals(DecodeCheck.Skipped, FileChannel.open(original.toPath()).use { verifier.verify(it, cleaned) })
        } finally {
            original.delete()
            cleaned.delete()
        }
    }

    private fun verifyStripped(name: String,
                               format: FileFormat): DecodeCheck = verifyStripped(name, IsoMediaHandler(format))

    private fun verifyStripped(name: String,
                               handler: FormatHandler,
                               options: StripOptions = StripOptions()): DecodeCheck {
        return strip(MediaFixtures.copyToCache(name), handler, options) { _, check -> check() }
    }

    private fun verifyStripped(bytes: ByteArray,
                               name: String,
                               handler: FormatHandler): DecodeCheck {
        val original = File.createTempFile("original", name, cacheDir)
        original.writeBytes(bytes)
        return strip(original, handler) { _, check -> check() }
    }

    private fun frames(count: Int,
                       header: Int,
                       size: Int): ByteArray = ByteArray(count * size) { if (it % size == 0) header.toByte() else 0 }

    private fun verifyDamaged(damage: (File) -> Unit): DecodeCheck {
        return strip(MediaFixtures.copyToCache("mp4-android.mp4"), IsoMediaHandler(FileFormat.Mp4)) { cleaned, check ->
            damage(cleaned)
            check()
        }
    }

    // Deletes the original afterward.
    private fun strip(original: File,
                      handler: FormatHandler,
                      options: StripOptions = StripOptions(),
                      block: (File, () -> DecodeCheck) -> DecodeCheck): DecodeCheck {
        val cleaned = File.createTempFile("cleaned", original.name, cacheDir)
        try {
            return FileChannel.open(original.toPath()).use { channel ->
                cleaned.outputStream().use { handler.strip(channel, it, options) }
                block(cleaned) { verifier.verify(channel, cleaned) }
            }
        } finally {
            original.delete()
            cleaned.delete()
        }
    }

    // endregion Methods
}
