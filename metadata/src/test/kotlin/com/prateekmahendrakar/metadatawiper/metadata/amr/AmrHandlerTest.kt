package com.prateekmahendrakar.metadatawiper.metadata.amr

import com.prateekmahendrakar.metadatawiper.metadata.FileFormat
import com.prateekmahendrakar.metadatawiper.metadata.FormatDetector
import com.prateekmahendrakar.metadatawiper.metadata.HandlerHarness
import com.prateekmahendrakar.metadatawiper.metadata.MalformedFileException
import com.prateekmahendrakar.metadatawiper.metadata.MetadataCategory
import com.prateekmahendrakar.metadatawiper.metadata.MetadataItem
import com.prateekmahendrakar.metadatawiper.metadata.MetadataLabel
import com.prateekmahendrakar.metadatawiper.metadata.UnsupportedFileException
import com.prateekmahendrakar.metadatawiper.metadata.UnsupportedReason
import com.prateekmahendrakar.metadatawiper.metadata.io.ByteArrayChannel
import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Assert.assertThrows
import org.junit.Test
import kotlin.random.Random

class AmrHandlerTest {

    // region State

    private val narrowband = HandlerHarness(AmrHandler(FileFormat.Amr))
    private val wideband = HandlerHarness(AmrHandler(FileFormat.AmrWb))

    // endregion State

    // region Methods

    @Test
    fun findsNothingInAPlainFile() {
        val input = narrowbandFile()

        assertEquals(FileFormat.Amr, FormatDetector.detect(ByteArrayChannel(input)))
        assertEquals(emptyList<MetadataItem>(), narrowband.inspect(input).items)
        assertArrayEquals(input, narrowband.strip(input).first)
    }

    @Test
    fun cutsDataAfterTheLastFrame() {
        for ((harness, audio) in listOf(narrowband to narrowbandFile(), wideband to widebandFile())) {
            // 0xFF has its padding bits set, so it can't start a frame; "TAG" can, as an AMR-NB SID frame.
            val input = audio + byteArrayOf(0xFF.toByte()) + "Alice".toByteArray() + ByteArray(122)
            val (output, report) = harness.strip(input)

            assertEquals(listOf(MetadataItem(MetadataCategory.EmbeddedMedia, MetadataLabel.AFTER_AUDIO, byteSize = 128)), report.removed)
            assertArrayEquals(audio, output)
        }
    }

    @Test
    fun keepsATruncatedLastFrame() {
        val input = narrowbandFile().let { it.copyOf(it.size - 5) }
        assertArrayEquals(input, narrowband.strip(input).first)
    }

    @Test
    fun stopsAtAReservedFrameType() {
        val audio = narrowbandFile()
        val input = audio + byteArrayOf((12 shl 3).toByte()) + ByteArray(40)
        assertArrayEquals(audio, narrowband.strip(input).first)
    }

    @Test
    fun refusesMultichannelFiles() {
        val input = "#!AMR_MC1.0\n".toByteArray() + ByteArray(4) + ByteArray(32)
        val error = assertThrows(UnsupportedFileException::class.java) { narrowband.inspect(input) }
        assertEquals(UnsupportedReason.NotYetSupported, error.reason)
    }

    @Test
    fun rejectsAFileWithoutTheMagicLine() {
        assertThrows(MalformedFileException::class.java) { narrowband.inspect("#!AM".toByteArray()) }
        assertThrows(MalformedFileException::class.java) { wideband.inspect(narrowbandFile()) }
    }

    // Every frame type with audio, then SID and no-data frames.
    private fun narrowbandFile(): ByteArray = "#!AMR\n".toByteArray() + frames(listOf(13, 14, 16, 18, 20, 21, 27, 32, 6, 7, 6, 6) + List(13) { 1 }, noData = 15)

    private fun widebandFile(): ByteArray = "#!AMR-WB\n".toByteArray() + frames(listOf(18, 24, 33, 37, 41, 47, 51, 59, 61, 6), noData = 15)

    private fun frames(lengths: List<Int>,
                       noData: Int): ByteArray {
        val random = Random(3)
        return lengths.withIndex().fold(ByteArray(0)) { all, (index, length) ->
            val frameType = if (length == 1) noData else index
            all + byteArrayOf((frameType shl 3 or 0x04).toByte()) + random.nextBytes(length - 1)
        }
    }

    // endregion Methods
}
