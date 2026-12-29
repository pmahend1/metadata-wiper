package com.prateekmahendrakar.metadatawiper.metadata.matroska

import com.prateekmahendrakar.metadatawiper.metadata.FileFormat
import com.prateekmahendrakar.metadatawiper.metadata.HandlerHarness
import com.prateekmahendrakar.metadatawiper.metadata.MalformedFileException
import com.prateekmahendrakar.metadatawiper.metadata.MetadataCategory
import com.prateekmahendrakar.metadatawiper.metadata.MetadataLabel
import com.prateekmahendrakar.metadatawiper.metadata.MetadataWarning
import com.prateekmahendrakar.metadatawiper.metadata.MetadataWarningKind
import com.prateekmahendrakar.metadatawiper.metadata.ebml.EbmlBuilder
import com.prateekmahendrakar.metadatawiper.metadata.ebml.EbmlId
import com.prateekmahendrakar.metadatawiper.metadata.ebml.EbmlReader
import com.prateekmahendrakar.metadatawiper.metadata.io.BinaryReader
import com.prateekmahendrakar.metadatawiper.metadata.io.ByteArrayChannel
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
import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Assert.assertThrows
import org.junit.Assert.assertTrue
import org.junit.Test
import java.util.zip.CRC32

// SEI user data inside MKV video frames, where a remuxed camcorder clip keeps its recording date and GPS.
class MatroskaVideoTest {

    // region State

    private val harness = HandlerHarness(MatroskaHandler(FileFormat.Matroska))

    private val mdpm = "MDPM".toByteArray()

    private val avcFrame = cameraFrame(VideoCodec.H264)
    private val avcTrack = track("V_MPEG4/ISO/AVC", decoderConfiguration(VideoCodec.H264, 4))

    private fun cameraFrame(codec: VideoCodec): ByteArray = lengthPrefixed(4, sei(codec, userData(mdpmUuid, cameraMdpm)), slice(codec, 0x41))

    // endregion State

    // region Methods

    @Test
    fun cleansTheCamcorderFixture() {
        val input = harness.fixture("mkv-camcorder.mkv")
        val result = harness.inspect(input)
        harness.assertHas(result.items, MetadataCategory.Location, MetadataLabel.RECORDING_DATA)
        harness.assertHas(result.items, MetadataCategory.DateTime, MetadataLabel.DATE_TIME_ORIGINAL, "2026:09:12 14:30:15")
        harness.assertHas(result.items, MetadataCategory.Location, MetadataLabel.GPS, "48.858219, 2.294500")
        assertEquals(emptyList<MetadataWarning>(), result.warnings)

        assertCleaned("mkv-camcorder.mkv", input)
    }

    @Test
    fun blanksUserDataInEveryKindOfBlock() {
        val hevcTrack = track("V_MPEGH/ISO/HEVC", decoderConfiguration(VideoCodec.Hevc, 4))
        val vfwTrack = track("V_MS/VFW/FOURCC", bitmapInfo("H264"))
        val startCodeFrame = annexB(sei(VideoCodec.H264, userData(mdpmUuid, cameraMdpm)), slice(VideoCodec.H264, 0x41))
        val cases = mapOf("simple block" to file(tracks(avcTrack), cluster(simpleBlock(avcFrame), simpleBlock(avcFrame))),
                          "block group" to file(tracks(hevcTrack), cluster(EbmlBuilder.master(EbmlId.BLOCK_GROUP,
                                                                                              EbmlBuilder.element(EbmlId.BLOCK, blockData(cameraFrame(VideoCodec.Hevc))),
                                                                                              EbmlBuilder.unsigned(0x9BL, 40)))),
                          "Video for Windows" to file(tracks(vfwTrack), cluster(simpleBlock(startCodeFrame))),
                          "tracks after the cluster" to file(cluster(simpleBlock(avcFrame)), tracks(avcTrack)))
        for ([name, input] in cases) {
            val items = harness.inspect(input).items
            harness.assertHas(items, MetadataCategory.DateTime, MetadataLabel.DATE_TIME_ORIGINAL, SeiTestData.CAMERA_DATE)
            harness.assertHas(items, MetadataCategory.Location, MetadataLabel.GPS, SeiTestData.CAMERA_POSITION)
            assertCleaned(name, input)
        }
    }

    @Test
    fun recomputesTheCrcOfEachChangedCluster() {
        val changed = EbmlBuilder.masterWithCrc(EbmlId.CLUSTER, EbmlBuilder.unsigned(0xE7L, 0), simpleBlock(avcFrame))
        val unchanged = EbmlBuilder.masterWithCrc(EbmlId.CLUSTER, simpleBlock(lengthPrefixed(4, slice(VideoCodec.H264, 0x42))))
        val input = EbmlBuilder.header("matroska") + EbmlBuilder.masterWithCrc(EbmlId.SEGMENT, tracks(avcTrack), changed, unchanged, changed)
        val output = assertCleaned("clusters with a CRC", input)

        val reader = EbmlReader(BinaryReader(ByteArrayChannel(output)))
        val segment = reader.readElement(EbmlBuilder.header("matroska").size.toLong(), output.size.toLong(), 0)
        val owners = listOf(segment) + reader.children(segment).filter { it.id == EbmlId.CLUSTER }
        assertEquals(4, owners.size)
        for (owner in owners) {
            val crc = reader.children(owner).first()
            val value = CRC32().apply { update(output, crc.end.toInt(), (owner.end - crc.end).toInt()) }.value
            assertArrayEquals(ByteArray(4) { (value shr (8 * it)).toByte() }, reader.readBytes(crc))
        }
    }

    @Test
    fun saysWhichVideoWasntChecked() {
        val compression = EbmlBuilder.master(EbmlId.CONTENT_ENCODINGS, EbmlBuilder.master(EbmlId.CONTENT_ENCODING, EbmlBuilder.unsigned(0x5031L, 0)))
        val cases = mapOf("V_MPEG2" to tracks(track("V_MPEG2")),
                          "XVID" to tracks(track("V_MS/VFW/FOURCC", bitmapInfo("XVID"))),
                          "V_MPEG4/ISO/AVC" to tracks(track("V_MPEG4/ISO/AVC")),
                          "V_MPEGH/ISO/HEVC" to tracks(track("V_MPEGH/ISO/HEVC", decoderConfiguration(VideoCodec.Hevc, 4), compression)),
                          "" to tracks(EbmlBuilder.master(EbmlId.TRACK_ENTRY, EbmlBuilder.unsigned(EbmlId.TRACK_NUMBER, 1), EbmlBuilder.unsigned(EbmlId.TRACK_TYPE, 1))))
        for ([codec, tracks] in cases) {
            val input = file(tracks, cluster(simpleBlock(avcFrame)))
            assertEquals(notChecked(codec), harness.inspect(input).warnings)
            assertArrayEquals(codec, input, harness.strip(input).first)
        }

        val laced = file(tracks(avcTrack), cluster(simpleBlock(avcFrame, flags = 0x86)))
        assertEquals(notChecked("H.264"), harness.inspect(laced).warnings)
    }

    @Test
    fun saysNothingAboutVideoThatHoldsNoUserData() {
        val audio = EbmlBuilder.master(EbmlId.TRACK_ENTRY, EbmlBuilder.unsigned(EbmlId.TRACK_NUMBER, 2), EbmlBuilder.unsigned(EbmlId.TRACK_TYPE, 2), EbmlBuilder.text(EbmlId.CODEC_ID, "A_AAC"))
        for (video in listOf(track("V_VP9"), track("V_PRORES"), track("V_MS/VFW/FOURCC", bitmapInfo("YUY2")))) {
            val result = harness.inspect(file(tracks(video, audio), cluster(simpleBlock(avcFrame))))
            assertEquals(emptyList<MetadataWarning>(), result.warnings)
            assertTrue(result.items.isEmpty())
        }
    }

    @Test
    fun rejectsABlockWithoutRoomForItsHeader() {
        val input = file(tracks(avcTrack), cluster(EbmlBuilder.element(EbmlId.SIMPLE_BLOCK, byteArrayOf(0x81.toByte(), 0, 0))))
        assertThrows(MalformedFileException::class.java) { harness.inspect(input) }
    }

    private fun assertCleaned(name: String,
                              input: ByteArray): ByteArray {
        assertTrue(name, input.indexOf(mdpm) > 0)
        val output = harness.strip(input).first
        assertEquals(name, input.size, output.size)
        assertEquals(name, -1, output.indexOf(mdpm))
        harness.assertOnlyKeptCategoriesRemain(name, output)
        assertArrayEquals(name, output, harness.strip(output).first)
        return output
    }

    private fun notChecked(codec: String): List<MetadataWarning> = listOf(MetadataWarning(MetadataWarningKind.VideoStreamNotChecked, listOf(codec)))

    private fun track(codecId: String,
                      codecData: ByteArray? = null,
                      vararg more: ByteArray): ByteArray {
        val codecPrivate = codecData?.let { EbmlBuilder.element(EbmlId.CODEC_PRIVATE, it) } ?: ByteArray(0)
        return EbmlBuilder.master(EbmlId.TRACK_ENTRY,
                                  EbmlBuilder.unsigned(EbmlId.TRACK_NUMBER, 1),
                                  EbmlBuilder.unsigned(EbmlId.TRACK_TYPE, 1),
                                  EbmlBuilder.text(EbmlId.CODEC_ID, codecId),
                                  codecPrivate,
                                  *more)
    }

    private fun tracks(vararg entries: ByteArray): ByteArray = EbmlBuilder.master(EbmlId.TRACKS, *entries)

    private fun cluster(vararg children: ByteArray): ByteArray = EbmlBuilder.master(EbmlId.CLUSTER, EbmlBuilder.unsigned(0xE7L, 0), *children)

    private fun simpleBlock(frame: ByteArray,
                            flags: Int = 0x80): ByteArray = EbmlBuilder.element(EbmlId.SIMPLE_BLOCK, blockData(frame, flags))

    // Track 1, timestamp 0, flags, then the frame.
    private fun blockData(frame: ByteArray,
                          flags: Int = 0): ByteArray = byteArrayOf(0x81.toByte(), 0, 0, flags.toByte()) + frame

    private fun file(vararg segmentChildren: ByteArray): ByteArray = EbmlBuilder.header("matroska") + EbmlBuilder.master(EbmlId.SEGMENT, *segmentChildren)

    // endregion Methods
}
