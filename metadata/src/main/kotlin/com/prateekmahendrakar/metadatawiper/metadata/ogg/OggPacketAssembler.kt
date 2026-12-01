package com.prateekmahendrakar.metadatawiper.metadata.ogg

import com.prateekmahendrakar.metadatawiper.metadata.MalformedFileException
import java.io.ByteArrayOutputStream

/*
 * Joins the segments of consecutive pages of one stream into packets. Only header packets
 * are assembled this way: audio packets are never loaded. A page must say it continues a
 * packet exactly when the page before it left one open.
 */
class OggPacketAssembler {

    // region State

    private var open: ByteArrayOutputStream? = null
    private var openPageCount = 0

    // True when the last page added ended inside a packet.
    val isOpen: Boolean
        get() = open != null

    companion object {
        const val MAX_PACKET_SIZE = 16 * 1024 * 1024
        const val MAX_PAGES_PER_PACKET = 1024
    }

    // endregion State

    // region Methods

    // The packets that end on [page], in order.
    fun add(page: OggPage): List<ByteArray> {
        if (page.isContinued != isOpen) {
            val expected = if (isOpen) "continue" else "start"
            throw MalformedFileException("Ogg page at offset ${page.start} doesn't $expected a packet as the page before it says")
        }
        val packets = mutableListOf<ByteArray>()
        var offset = page.payloadOffset
        if (isOpen) {
            openPageCount++
            if (openPageCount > MAX_PAGES_PER_PACKET) {
                throw MalformedFileException("Ogg header packet spans more than $MAX_PAGES_PER_PACKET pages")
            }
        }
        for (segment in 0 until page.segmentCount) {
            val length = page.lacing(segment)
            val packet = open ?: ByteArrayOutputStream().also {
                open = it
                openPageCount = 1
            }
            if (packet.size() + length > MAX_PACKET_SIZE) {
                throw MalformedFileException("Ogg header packet is larger than $MAX_PACKET_SIZE bytes")
            }
            packet.write(page.bytes, offset, length)
            offset += length
            if (length < OggPage.MAX_SEGMENT_SIZE) {
                packets += packet.toByteArray()
                open = null
            }
        }
        return packets
    }

    // endregion Methods
}
