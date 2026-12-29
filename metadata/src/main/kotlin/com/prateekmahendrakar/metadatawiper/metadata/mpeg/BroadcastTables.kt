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
 * Null packets are padding, so one that holds something is emptied. Packets on a PID that nothing
 * lists are counted for a warning.
 */
class BroadcastTables(private val programPids: Set<Int>) {

    // region State

    private val tablePids = (FIRST_TABLE_PID..LAST_TABLE_PID).toSet() + SELECTION_PIDS - programPids
    private var tableBytes = 0L
    private var paddingBytes = 0L
    private var service = ""

    val blanked: List<BlankedRange>
        field = mutableListOf()

    var unlistedBytes = 0L
        private set

    // True when something was found, so the rest of the file has to be read too.
    val hasFindings: Boolean
        get() = blanked.isNotEmpty() || unlistedBytes > 0

    private companion object {
        // NIT, SDT, EIT, RST, then TDT and TOT.
        const val FIRST_TABLE_PID = 0x10
        const val SERVICE_PID = 0x11
        const val LAST_TABLE_PID = 0x14

        // DIT and SIT, which recorders write in place of the tables above.
        private val SELECTION_PIDS = setOf(0x1E, 0x1F)

        // PAT, CAT, TSDT and IPMP control information.
        const val LAST_SYSTEM_PID = 0x03
        const val NULL_PID = 0x1FFF

        // The sync byte, PID 0x1FFF, and a payload of 0xFF.
        val NULL_PACKET_HEADER = byteArrayOf(0x47, 0x1F, 0xFF.toByte(), 0x10)
        const val NULL_PACKET_FILL = 0xFF.toByte()
    }

    // endregion State

    // region Methods

    fun visit(packet: TransportPacket) {
        when (packet.pid) {
            in tablePids -> visitTable(packet)
            NULL_PID -> if (isEmpty(packet) == false) {
                paddingBytes += TransportPacketReader.TS_PACKET_SIZE
                blank(packet)
            }
            !in programPids -> if (packet.pid > LAST_SYSTEM_PID) {
                unlistedBytes += TransportPacketReader.TS_PACKET_SIZE
            }
        }
    }

    private fun visitTable(packet: TransportPacket) {
        if (packet.pid == SERVICE_PID && packet.startsUnit && service.isEmpty()) {
            service = ServiceName.read(packet.bytes, packet.payloadStart, packet.payloadEnd)
        }
        tableBytes += TransportPacketReader.TS_PACKET_SIZE
        blank(packet)
    }

    // Padding is all 0xFF or all zeros.
    private fun isEmpty(packet: TransportPacket): Boolean {
        val payload = packet.payloadStart until packet.payloadEnd
        return payload.all { packet.bytes[it] == NULL_PACKET_FILL } || payload.all { packet.bytes[it] == 0.toByte() }
    }

    private fun blank(packet: TransportPacket) {
        blanked += BlankedRange(FileSpan(packet.fileOffset, packet.fileOffset + TransportPacketReader.TS_PACKET_SIZE), NULL_PACKET_HEADER, NULL_PACKET_FILL)
    }

    fun items(): List<MetadataItem> {
        val items = mutableListOf<MetadataItem>()
        if (tableBytes > 0) {
            items += MetadataItem(MetadataCategory.Other, MetadataLabel.BROADCAST_INFO, service, tableBytes)
        }
        if (paddingBytes > 0) {
            items += MetadataItem(MetadataCategory.Other, MetadataLabel.LEFTOVER_DATA, byteSize = paddingBytes)
        }
        return items
    }

    // endregion Methods
}
