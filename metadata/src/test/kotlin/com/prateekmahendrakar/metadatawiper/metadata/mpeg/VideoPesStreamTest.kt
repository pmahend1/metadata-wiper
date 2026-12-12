package com.prateekmahendrakar.metadatawiper.metadata.mpeg

import com.prateekmahendrakar.metadatawiper.metadata.MalformedFileException
import com.prateekmahendrakar.metadatawiper.metadata.nal.AnnexBNalSplitter
import com.prateekmahendrakar.metadatawiper.metadata.nal.NalUnit
import com.prateekmahendrakar.metadatawiper.metadata.nal.VideoCodec
import org.junit.Assert.assertEquals
import org.junit.Assert.assertThrows
import org.junit.Test

class VideoPesStreamTest {

    // region State

    private val units = mutableListOf<NalUnit>()
    private val stream = VideoPesStream(0x100, AnnexBNalSplitter(VideoCodec.H264) { units += it })

    // A PES header with 5 bytes of header data, for a PTS.
    private val header = byteArrayOf(0, 0, 1, 0xE0.toByte(), 0, 0, 0x80.toByte(), 0x80.toByte(), 5)
    private val sei = byteArrayOf(0, 0, 1, 6, 5, 1, 0x2A, 0x80.toByte())

    // endregion State

    // region Methods

    @Test
    fun readsAHeaderAndItsDataSplitAcrossPackets() {
        stream.feed(packet(header.copyOfRange(0, 4), startsUnit = true))
        stream.feed(packet(header.copyOfRange(4, header.size)))
        stream.feed(packet(ByteArray(5) + sei))
        stream.finish()

        assertEquals(listOf(sei.drop(3)), units.map { it.bytes.toList() })
    }

    @Test
    fun rejectsAUnitThatDoesntStartWithAVideoHeader() {
        val cases = mapOf("second prefix byte" to byteArrayOf(0, 1, 1, 0xE0.toByte()),
                          "third prefix byte" to byteArrayOf(0, 0, 0, 0xE0.toByte()),
                          "audio stream" to byteArrayOf(0, 0, 1, 0xC0.toByte()))
        for ([name, start] in cases) {
            val unit = start + header.copyOfRange(start.size, header.size)
            val stream = VideoPesStream(0x100, AnnexBNalSplitter(VideoCodec.H264) {})
            assertThrows(name, MalformedFileException::class.java) { stream.feed(packet(unit, startsUnit = true)) }
        }
    }

    private fun packet(payload: ByteArray,
                       startsUnit: Boolean = false): TransportPacket {
        return TransportPacket().apply {
            bytes = payload
            payloadEnd = payload.size
            this.startsUnit = startsUnit
        }
    }

    // endregion Methods
}
