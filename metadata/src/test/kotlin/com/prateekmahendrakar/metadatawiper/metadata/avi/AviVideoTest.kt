package com.prateekmahendrakar.metadatawiper.metadata.avi

import com.prateekmahendrakar.metadatawiper.metadata.HandlerHarness
import com.prateekmahendrakar.metadatawiper.metadata.MetadataCategory
import com.prateekmahendrakar.metadatawiper.metadata.MetadataLabel
import com.prateekmahendrakar.metadatawiper.metadata.MetadataWarning
import com.prateekmahendrakar.metadatawiper.metadata.MetadataWarningKind
import com.prateekmahendrakar.metadatawiper.metadata.nal.SeiTestData
import com.prateekmahendrakar.metadatawiper.metadata.nal.SeiTestData.annexB
import com.prateekmahendrakar.metadatawiper.metadata.nal.SeiTestData.bitmapInfo
import com.prateekmahendrakar.metadatawiper.metadata.nal.SeiTestData.cameraMdpm
import com.prateekmahendrakar.metadatawiper.metadata.nal.SeiTestData.decoderConfiguration
import com.prateekmahendrakar.metadatawiper.metadata.nal.SeiTestData.indexOf
import com.prateekmahendrakar.metadatawiper.metadata.nal.SeiTestData.lengthPrefixed
import com.prateekmahendrakar.metadatawiper.metadata.nal.SeiTestData.mdpmUuid
import com.prateekmahendrakar.metadatawiper.metadata.nal.SeiTestData.sei
import com.prateekmahendrakar.metadatawiper.metadata.nal.SeiTestData.slice
import com.prateekmahendrakar.metadatawiper.metadata.nal.SeiTestData.userData
import com.prateekmahendrakar.metadatawiper.metadata.nal.VideoCodec
import com.prateekmahendrakar.metadatawiper.metadata.riff.RiffBuilder.ascii
import com.prateekmahendrakar.metadatawiper.metadata.riff.RiffBuilder.chunk
import com.prateekmahendrakar.metadatawiper.metadata.riff.RiffBuilder.list
import com.prateekmahendrakar.metadatawiper.metadata.riff.RiffBuilder.riff
import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

// SEI user data inside AVI video frames, where a remuxed camcorder clip keeps its recording date and GPS.
class AviVideoTest {

    // region State

    private val harness = HandlerHarness(AviHandler())

    private val mdpm = "MDPM".toByteArray()
    private val cameraSei = sei(VideoCodec.H264, userData(mdpmUuid, cameraMdpm))

    // An odd length, so each chunk has a pad byte that isn't part of its frame.
    private val startCodeFrame = annexB(cameraSei, slice(VideoCodec.H264, 0x41)).let { if (it.size % 2 == 0) annexB(cameraSei, slice(VideoCodec.H264, 0x41, 49)) else it }

    private val audio = stream("auds", ByteArray(16))
    private val h264 = stream("vids", bitmapInfo("H264"))

    // endregion State

    // region Methods

    @Test
    fun cleansTheCamcorderFixture() {
        val input = harness.fixture("avi-camcorder.avi")
        val result = harness.inspect(input)
        harness.assertHas(result.items, MetadataCategory.Location, MetadataLabel.RECORDING_DATA)
        harness.assertHas(result.items, MetadataCategory.DateTime, MetadataLabel.DATE_TIME_ORIGINAL, "2026:09:12 14:30:15")
        harness.assertHas(result.items, MetadataCategory.Location, MetadataLabel.GPS, "48.858219, 2.294500")
        assertEquals(emptyList<MetadataWarning>(), result.warnings)

        assertCleaned("avi-camcorder.avi", input)
    }

    @Test
    fun blanksUserDataWhereverFramesAre() {
        val avc = stream("vids", bitmapInfo("avc1", decoderConfiguration(VideoCodec.H264, 4)))
        val frame = chunk("00dc", startCodeFrame)
        val cases = mapOf("start codes" to avi(listOf(h264), frame, frame),
                          "lengths" to avi(listOf(avc), chunk("00dc", lengthPrefixed(4, cameraSei, slice(VideoCodec.H264, 0x41)))),
                          "second stream" to avi(listOf(audio, h264), chunk("00wb", ByteArray(20)), chunk("01db", startCodeFrame)),
                          "record list" to avi(listOf(h264), chunk("ix00", ByteArray(24)), list("rec ", frame), chunk("00dc", ByteArray(0))),
                          "continuation" to avi(listOf(h264), chunk("00dc", annexB(slice(VideoCodec.H264, 0x41)))) + riff("AVIX", list("movi", frame)))
        for ([name, input] in cases) {
            val result = harness.inspect(input)
            harness.assertHas(result.items, MetadataCategory.DateTime, MetadataLabel.DATE_TIME_ORIGINAL, SeiTestData.CAMERA_DATE)
            harness.assertHas(result.items, MetadataCategory.Location, MetadataLabel.GPS, SeiTestData.CAMERA_POSITION)
            assertEquals(name, emptyList<MetadataWarning>(), result.warnings)
            assertCleaned(name, input)
        }
    }

    @Test
    fun saysWhichVideoWasntChecked() {
        val cases = mapOf("XVID" to stream("vids", bitmapInfo("XVID")),
                          "0x0" to list("strl", chunk("strh", ascii("vids") + ByteArray(52))),
                          "DV" to stream("iavs", ByteArray(32)))
        for ([codec, stream] in cases) {
            val input = avi(listOf(stream), chunk("00dc", startCodeFrame))
            assertEquals(notChecked(codec), harness.inspect(input).warnings)
            assertArrayEquals(codec, input, harness.strip(input).first)
        }
    }

    @Test
    fun saysNothingAboutVideoThatHoldsNoUserData() {
        val input = avi(listOf(stream("vids", bitmapInfo("I420")), list("strl", chunk("strh", ByteArray(2)))), chunk("00dc", ByteArray(64) { 5 }))
        assertEquals(emptyList<MetadataWarning>(), harness.inspect(input).warnings)
    }

    // Players skip over damage in the movie list, so the rest of the file is still cleaned.
    @Test
    fun warnsAboutADamagedMovieList() {
        val input = avi(listOf(h264), chunk("00dc", startCodeFrame), ascii("odd"))
        val [output, report] = harness.strip(input)
        assertEquals(notChecked("H.264"), report.warnings)
        assertEquals(-1, output.indexOf(mdpm))
    }

    private fun assertCleaned(name: String,
                              input: ByteArray) {
        assertTrue(name, input.indexOf(mdpm) > 0)
        val output = harness.strip(input).first
        assertEquals(name, input.size, output.size)
        assertEquals(name, -1, output.indexOf(mdpm))
        harness.assertOnlyKeptCategoriesRemain(name, output)
        assertArrayEquals(name, output, harness.strip(output).first)
    }

    private fun notChecked(codec: String): List<MetadataWarning> = listOf(MetadataWarning(MetadataWarningKind.VideoStreamNotChecked, listOf(codec)))

    private fun stream(type: String,
                       format: ByteArray): ByteArray = list("strl", chunk("strh", ascii(type) + ByteArray(52)), chunk("strf", format))

    private fun avi(streams: List<ByteArray>,
                    vararg movie: ByteArray): ByteArray = riff("AVI ", list("hdrl", chunk("avih", ByteArray(56)), *streams.toTypedArray()), list("movi", *movie))

    // endregion Methods
}
