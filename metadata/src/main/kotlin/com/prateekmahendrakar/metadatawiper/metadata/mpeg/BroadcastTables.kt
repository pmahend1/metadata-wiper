package com.prateekmahendrakar.metadatawiper.metadata.mpeg

import com.prateekmahendrakar.metadatawiper.metadata.MetadataCategory
import com.prateekmahendrakar.metadatawiper.metadata.MetadataItem
import com.prateekmahendrakar.metadatawiper.metadata.MetadataLabel
import com.prateekmahendrakar.metadatawiper.metadata.io.BlankedRange
import com.prateekmahendrakar.metadatawiper.metadata.io.FileSpan

/*
 * Finds the DVB tables that describe a broadcast rather than how to play it: the network, the
 * channel and its provider, program titles, and the time of day. They're on fixed PIDs that
 * players don't need, so each of their packets becomes a null packet, which every demuxer skips.
 * Nothing moves. A PID a program does use (`programPids`) is never touched, whatever its number.
 */
class BroadcastTables(programPids: Set<Int>) {

    // region State

    private val tablePids = (FIRST_TABLE_PID..LAST_TABLE_PID).toSet() - programPids
    private var service = ""

    val blanked: List<BlankedRange>
        field = mutableListOf()

    private companion object {
        // NIT, SDT, EIT, RST, then TDT and TOT.
        const val FIRST_TABLE_PID = 0x10
        const val SERVICE_PID = 0x11
        const val LAST_TABLE_PID = 0x14

        // The sync byte, PID 0x1FFF, and a payload of 0xFF.
        val NULL_PACKET_HEADER = byteArrayOf(0x47, 0x1F, 0xFF.toByte(), 0x10)
        const val NULL_PACKET_FILL = 0xFF.toByte()
    }

    // endregion State

    // region Methods

    fun visit(packet: TransportPacket) {
        if (packet.pid !in tablePids) {
            return
        }
        if (packet.pid == SERVICE_PID && packet.startsUnit && service.isEmpty()) {
            service = ServiceName.read(packet.bytes, packet.payloadStart, packet.payloadEnd)
        }
        blanked += BlankedRange(FileSpan(packet.fileOffset, packet.fileOffset + TransportPacketReader.TS_PACKET_SIZE), NULL_PACKET_HEADER, NULL_PACKET_FILL)
    }

    fun items(): List<MetadataItem> {
        if (blanked.isEmpty()) {
            return emptyList()
        }
        return listOf(MetadataItem(MetadataCategory.Other, MetadataLabel.BROADCAST_INFO, service, blanked.sumOf { it.span.length }))
    }

    // endregion Methods
}
