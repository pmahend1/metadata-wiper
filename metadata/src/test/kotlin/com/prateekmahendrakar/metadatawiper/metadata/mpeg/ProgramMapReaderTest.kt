package com.prateekmahendrakar.metadatawiper.metadata.mpeg

import com.prateekmahendrakar.metadatawiper.metadata.MalformedFileException
import com.prateekmahendrakar.metadatawiper.metadata.UnsupportedFileException
import com.prateekmahendrakar.metadatawiper.metadata.io.BinaryReader
import com.prateekmahendrakar.metadatawiper.metadata.io.ByteArrayChannel
import com.prateekmahendrakar.metadatawiper.metadata.isobmff.TestBoxes.concat
import org.junit.Assert.assertEquals
import org.junit.Assert.assertThrows
import org.junit.Assert.assertTrue
import org.junit.Test

// Program tables packet by packet, for what the stream builder doesn't write.
class ProgramMapReaderTest {

    // region State

    private val mapPid = 0x1000
    private val programMap = table(0x02,
                                   concat(header(),
                                          u16(0xE100),
                                          u16(0xF000),
                                          stream(0x1B, 0x100, byteArrayOf(0x0A, 4) + "eng".toByteArray() + 0),
                                          stream(0x15, 0x101, TransportStreamBuilder.registration("KLV")),
                                          stream(0x15, 0x102, TransportStreamBuilder.registration("ID3 ")),
                                          stream(0x15, 0x103, TransportStreamBuilder.registration("KLVA"))))

    // endregion State

    // region Methods

    @Test
    fun readsTablesAroundPacketsItSkips() {
        // Program 0 names the network information table, so it's no program map.
        val association = table(0x00, concat(header(), u16(0), u16(0xE010), u16(1), u16(0xE000 or mapPid)))
        val anotherAssociation = table(0x00, concat(header(), u16(2), u16(0xE000 or 0x1001)))
        // The pointer field leaves only two bytes of the section in its first packet.
        val pointer = TransportStreamBuilder.PAYLOAD_SIZE - 3
        val input = concat(packet(0, byteArrayOf(183.toByte()), control = 0x20),
                           packet(0, association, startsUnit = false),
                           packet(0, start(table(0x42, header()))),
                           packet(0, byteArrayOf(pointer.toByte()) + ByteArray(pointer) + association.copyOf(2)),
                           packet(0, association.copyOfRange(2, association.size), startsUnit = false),
                           packet(0, start(anotherAssociation)),
                           packet(mapPid, start(table(0xC0, header()))),
                           packet(mapPid, start(programMap)))

        assertEquals(listOf(ElementaryStream(0x100, 0x1B, StreamLabel.None),
                            ElementaryStream(0x101, 0x15, StreamLabel.None),
                            ElementaryStream(0x102, 0x15, StreamLabel.None),
                            ElementaryStream(0x103, 0x15, StreamLabel.Klv)),
                     read(input))
    }

    @Test
    fun refusesATableWithMoreSectionsToCome() {
        val association = table(0x00, concat(u16(1), byteArrayOf(0xC1.toByte(), 0, 1), u16(1), u16(0xE000 or mapPid)))
        assertThrows(UnsupportedFileException::class.java) { read(packet(0, start(association))) }
    }

    @Test
    fun rejectsDamagedPackets() {
        val association = packet(0, start(table(0x00, concat(header(), u16(1), u16(0xE000 or mapPid)))))
        val pastItsEnd = packet(0, byteArrayOf(184.toByte()), control = 0x30)
        // Only the first three packets are checked for a sync byte up front.
        val noSync = association.copyOf().also { it[0] = 0 }
        val cases = mapOf("adaptation field past its end" to association + association + association + pastItsEnd,
                          "has no sync byte" to association + association + association + noSync)
        for ([message, input] in cases) {
            val failure = assertThrows(message, MalformedFileException::class.java) { read(input) }
            assertTrue("$message: ${failure.message}", failure.message!!.contains(message))
        }
    }

    private fun read(input: ByteArray): List<ElementaryStream> = ProgramMapReader(TransportPacketReader(BinaryReader(ByteArrayChannel(input)))).read()

    // One 188-byte packet, its payload padded with 0xFF.
    private fun packet(pid: Int,
                       payload: ByteArray,
                       startsUnit: Boolean = true,
                       control: Int = 0x10): ByteArray {
        val first = byteArrayOf(0x47, ((if (startsUnit) 0x40 else 0) or (pid shr 8)).toByte(), pid.toByte(), control.toByte())
        return first + payload + ByteArray(TransportStreamBuilder.PAYLOAD_SIZE - payload.size) { 0xFF.toByte() }
    }

    // A section with a CRC this reader doesn't check.
    private fun table(id: Int,
                      body: ByteArray): ByteArray = byteArrayOf(id.toByte()) + u16(0xB000 or (body.size + 4)) + body + ByteArray(4)

    // A unit-start payload: a zero pointer field, then the section.
    private fun start(section: ByteArray): ByteArray = byteArrayOf(0) + section

    // The table id extension, version and section 0 of 0.
    private fun header(): ByteArray = u16(1) + byteArrayOf(0xC1.toByte(), 0, 0)

    private fun stream(type: Int,
                       pid: Int,
                       descriptors: ByteArray): ByteArray = byteArrayOf(type.toByte()) + u16(0xE000 or pid) + u16(0xF000 or descriptors.size) + descriptors

    private fun u16(value: Int): ByteArray = byteArrayOf((value shr 8).toByte(), value.toByte())

    // endregion Methods
}
