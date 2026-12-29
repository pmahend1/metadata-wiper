package com.prateekmahendrakar.metadatawiper.metadata

import com.prateekmahendrakar.metadatawiper.metadata.amr.AmrHandler
import com.prateekmahendrakar.metadatawiper.metadata.audiotag.Id3Builder
import com.prateekmahendrakar.metadatawiper.metadata.audiotag.TrailingTagBuilder
import com.prateekmahendrakar.metadatawiper.metadata.flac.FlacBlockReader
import com.prateekmahendrakar.metadatawiper.metadata.flac.FlacBuilder
import com.prateekmahendrakar.metadatawiper.metadata.flac.FlacHandler
import com.prateekmahendrakar.metadatawiper.metadata.mpegaudio.AudioFrames
import com.prateekmahendrakar.metadatawiper.metadata.mpegaudio.MpegAudioHandler
import com.prateekmahendrakar.metadatawiper.metadata.ogg.OggBuilder
import com.prateekmahendrakar.metadatawiper.metadata.ogg.OggCodec
import com.prateekmahendrakar.metadatawiper.metadata.ogg.OggHandler
import com.prateekmahendrakar.metadatawiper.metadata.riff.RiffBuilder.chunk
import com.prateekmahendrakar.metadatawiper.metadata.riff.RiffBuilder.list
import com.prateekmahendrakar.metadatawiper.metadata.riff.RiffBuilder.riff
import com.prateekmahendrakar.metadatawiper.metadata.wav.WavHandler
import org.junit.Test

// A marker in every place an audio file can hold metadata, padding or leftovers.
class AudioMarkerTest {

    // region State

    private val marker = MarkerHarness.bytes

    // endregion State

    // region Methods

    @Test
    fun cleansMp3AndAac() {
        val id3 = Id3Builder.tag(listOf(Id3Builder.frame("PRIV", marker)))
        for ([format, frames] in listOf(FileFormat.Mp3 to AudioFrames.mp3Stream(6), FileFormat.Aac to AudioFrames.adtsStream(6))) {
            val harness = MarkerHarness(MpegAudioHandler(format))
            harness.assertRemoved(mapOf("ID3 tag" to id3 + frames,
                                        "ID3 padding" to Id3Builder.tag(listOf(Id3Builder.frame("PRIV", ByteArray(4)))).let { grownTag(it) } + frames,
                                        "ID3v1 tag" to frames + TrailingTagBuilder.id3v1(comment = MarkerHarness.TEXT),
                                        "APE tag" to frames + TrailingTagBuilder.ape(listOf(TrailingTagBuilder.apeText("Note", MarkerHarness.TEXT))),
                                        "after the audio" to frames + marker))
            harness.assertWarned(mapOf("between frames" to frames + marker + frames),
                                 MetadataWarning(MetadataWarningKind.UnreferencedDataKept, listOf(marker.size.toString())))
        }
    }

    @Test
    fun cleansFlac() {
        val harness = MarkerHarness(FlacHandler())
        val real = harness.fixture("flac-tags.flac")
        fun file(type: Int): ByteArray = FlacBuilder.flac(listOf(FlacBlockReader.STREAMINFO to FlacBuilder.streamInfo(), type to marker))
        harness.assertRemoved(mapOf("application block" to file(FlacBlockReader.APPLICATION),
                                    "padding" to file(FlacBlockReader.PADDING),
                                    "damaged comment" to file(FlacBlockReader.VORBIS_COMMENT),
                                    "damaged picture" to file(FlacBlockReader.PICTURE),
                                    "unknown block" to file(99),
                                    "ID3v1 tag" to real + TrailingTagBuilder.id3v1(comment = MarkerHarness.TEXT),
                                    "after the audio" to real + marker))
        // Without a frame to go by, there's no telling where the audio ends.
        harness.assertWarned(mapOf("after audio that can't be read" to FlacBuilder.flac(listOf(FlacBlockReader.STREAMINFO to FlacBuilder.streamInfo()),
                                                                                       byteArrayOf(0xFF.toByte(), 0xF8.toByte()) + marker)),
                             MetadataWarning(MetadataWarningKind.UnreferencedDataKept, listOf((marker.size + 2).toString())))
    }

    @Test
    fun cleansOgg() {
        val vorbis = MarkerHarness(OggHandler(FileFormat.Ogg))
        vorbis.assertRemoved(mapOf("comment" to OggBuilder.vorbis(OggBuilder.comment(OggCodec.Vorbis, "vendor", "NOTE=${MarkerHarness.TEXT}")),
                                   "vendor" to OggBuilder.vorbis(OggBuilder.comment(OggCodec.Vorbis, MarkerHarness.TEXT)),
                                   "after the audio" to OggBuilder.vorbis() + marker))
        val opus = MarkerHarness(OggHandler(FileFormat.Opus))
        opus.assertRemoved(mapOf("comment" to OggBuilder.opus(OggBuilder.comment(OggCodec.Opus, "vendor", "NOTE=${MarkerHarness.TEXT}")),
                                 "after the comments" to OggBuilder.opus(OggBuilder.comment(OggCodec.Opus, "vendor", after = marker)),
                                 "after the audio" to OggBuilder.opus() + marker))
    }

    @Test
    fun cleansWav() {
        val harness = MarkerHarness(WavHandler())
        val format = chunk("fmt ", byteArrayOf(1, 0, 1, 0, 0x40, 0x1F, 0, 0, 0x80.toByte(), 0x3E, 0, 0, 2, 0, 16, 0))
        val data = chunk("data", ByteArray(400) { (it * 7).toByte() })
        // The sampler's own data follows the 36 fixed bytes, which name the sampler first.
        val sampler = chunk("smpl", ByteArray(32) + byteArrayOf(marker.size.toByte(), 0, 0, 0) + marker)
        val chunks = mapOf("broadcast extension" to chunk("bext", marker + ByteArray(602)),
                           "info list" to list("INFO", chunk("ICMT", marker)),
                           "unknown chunk" to chunk("ABCD", marker),
                           "padding" to chunk("JUNK", marker),
                           "level chunk's time and reserved bytes" to chunk("levl", ByteArray(32) + marker + ByteArray(73) + ByteArray(8)),
                           "sampler data" to sampler,
                           "sampler chunk cut short" to chunk("smpl", marker))
        harness.assertRemoved(chunks.mapValues { riff("WAVE", format, it.value, data) } +
                              ("after the audio" to riff("WAVE", format, data) + marker))
    }

    @Test
    fun cleansAmr() {
        val silence = ByteArray(3 * 13) { if (it % 13 == 0) 0x04 else 0 }
        MarkerHarness(AmrHandler(FileFormat.Amr)).assertRemoved(mapOf("after the audio" to "#!AMR\n".toByteArray() + silence + 0xFF.toByte() + marker))
    }

    // Leftovers in an ID3 tag's padding, which taggers reuse without zeroing.
    private fun grownTag(tag: ByteArray): ByteArray {
        val size = tag.size - 10 + 1 + marker.size
        return tag.copyOf(6) + Id3Builder.synchsafe(size.toLong()) + tag.copyOfRange(10, tag.size) + 0 + marker
    }

    // endregion Methods
}
