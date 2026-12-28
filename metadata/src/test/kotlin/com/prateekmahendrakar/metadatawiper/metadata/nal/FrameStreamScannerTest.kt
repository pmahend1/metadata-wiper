package com.prateekmahendrakar.metadatawiper.metadata.nal

import com.prateekmahendrakar.metadatawiper.metadata.MetadataLabel
import com.prateekmahendrakar.metadatawiper.metadata.MetadataWarning
import com.prateekmahendrakar.metadatawiper.metadata.MetadataWarningKind
import com.prateekmahendrakar.metadatawiper.metadata.io.BinaryReader
import com.prateekmahendrakar.metadatawiper.metadata.io.ByteArrayChannel
import com.prateekmahendrakar.metadatawiper.metadata.io.FileSpan
import com.prateekmahendrakar.metadatawiper.metadata.nal.SeiTestData.annexB
import com.prateekmahendrakar.metadatawiper.metadata.nal.SeiTestData.cameraMdpm
import com.prateekmahendrakar.metadatawiper.metadata.nal.SeiTestData.lengthPrefixed
import com.prateekmahendrakar.metadatawiper.metadata.nal.SeiTestData.mdpmUuid
import com.prateekmahendrakar.metadatawiper.metadata.nal.SeiTestData.sei
import com.prateekmahendrakar.metadatawiper.metadata.nal.SeiTestData.slice
import com.prateekmahendrakar.metadatawiper.metadata.nal.SeiTestData.userData
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class FrameStreamScannerTest {

    // region State

    private val cameraSei = sei(VideoCodec.H264, userData(mdpmUuid, cameraMdpm))
    private val picture = slice(VideoCodec.H264, 0x41, 400)
    private val h264NotChecked = listOf(MetadataWarning(MetadataWarningKind.VideoStreamNotChecked, listOf("H.264")))

    private val startCodes = FrameFormat(VideoCodec.H264, lengthSize = null)
    private val lengths = FrameFormat(VideoCodec.H264, lengthSize = 4)

    // endregion State

    // region Methods

    @Test
    fun readsBothWaysOfSplittingFrames() {
        val cases = listOf(startCodes to annexB(cameraSei, picture),
                           startCodes to byteArrayOf(0, 0, 1) + cameraSei + annexB(picture),
                           lengths to lengthPrefixed(4, cameraSei, picture),
                           lengths to annexB(cameraSei, picture),
                           lengths to byteArrayOf(0, 0, 1) + cameraSei + annexB(picture))
        for ([index, case] in cases.withIndex()) {
            val scanner = scan(case.first, case.second)
            assertEquals("Case $index", emptyList<MetadataWarning>(), scanner.warnings)
            assertEquals("Case $index", cameraMdpm.size.toLong(), recordingBytes(scanner))
            assertTrue("Case $index", scanner.blanked.isNotEmpty())
        }
    }

    // A frame longer than one read, with the user data at its far end.
    @Test
    fun readsLongFramesWithStartCodes() {
        assertEquals(cameraMdpm.size.toLong(), recordingBytes(scan(startCodes, annexB(slice(VideoCodec.H264, 0x41, 200_000), cameraSei))))
    }

    @Test
    fun notesFramesItCantSplit() {
        val noStopBit = annexB(byteArrayOf(0x06, 5, 40) + ByteArray(40) { 1 })
        for (frame in listOf(ByteArray(64) { 0x55 }, noStopBit)) {
            for (format in listOf(startCodes, lengths)) {
                assertEquals(h264NotChecked, scan(format, frame).warnings)
            }
        }
    }

    @Test
    fun ignoresFramesTooSmallForUserData() {
        val scanner = scan(startCodes, ByteArray(15) { 0x55 })
        assertEquals(emptyList<MetadataWarning>(), scanner.warnings)
    }

    // Reading frames with start codes costs their whole length, so it stops once a sample of them had no user data.
    @Test
    fun samplesFramesWithStartCodes() {
        val large = annexB(slice(VideoCodec.H264, 0x41, AnnexBNalSplitter.USER_DATA_SAMPLE_SIZE.toInt()))
        val camera = annexB(cameraSei, picture)
        assertTrue(scan(startCodes, large, camera).items().isEmpty())
        assertEquals(cameraMdpm.size * 2L, recordingBytes(scan(startCodes, camera, large, camera)))
    }

    private fun scan(format: FrameFormat,
                     vararg frames: ByteArray): FrameStreamScanner {
        val file = frames.fold(ByteArray(0)) { all, frame -> all + frame }
        val scanner = FrameStreamScanner(BinaryReader(ByteArrayChannel(file)))
        var start = 0L
        for (frame in frames) {
            scanner.scan(format, FileSpan(start, start + frame.size))
            start += frame.size
        }
        return scanner
    }

    private fun recordingBytes(scanner: FrameStreamScanner): Long = scanner.items().single { it.label == MetadataLabel.RECORDING_DATA }.byteSize

    // endregion Methods
}
