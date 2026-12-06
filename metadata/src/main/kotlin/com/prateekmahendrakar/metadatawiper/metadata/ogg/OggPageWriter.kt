package com.prateekmahendrakar.metadatawiper.metadata.ogg

import java.io.ByteArrayOutputStream
import java.nio.ByteBuffer
import java.nio.ByteOrder

// Builds Ogg pages, each with a correct CRC.
object OggPageWriter {

    // region State

    private const val VERSION: Byte = 0

    // endregion State

    // region Methods

    /*
     * Lays [packets] out in as few pages as fit them, numbered from [firstSequence]. Header
     * packets sit at granule position 0, so a page on which a packet ends gets 0 and one that
     * only carries part of a packet gets -1. The last packet ends its page, so whatever the
     * stream holds next starts on a fresh page. [lastPageFlags] are added to the last page.
     */
    fun paginate(packets: List<ByteArray>,
                 serial: Int,
                 firstSequence: Int,
                 lastPageFlags: Int = 0): List<ByteArray> {
        val segments = packets.flatMap { packet -> segmentsOf(packet).map { packet to it } }
        val pages = segments.chunked(OggPage.MAX_SEGMENTS)
        var isContinued = false
        return pages.mapIndexed { index, page ->
            val lacing = ByteArray(page.size) { page[it].second.length.toByte() }
            val payload = ByteArrayOutputStream()
            for ([packet, segment] in page) {
                payload.write(packet, segment.first, segment.length)
            }
            val endsPacket = page.any { it.second.length < OggPage.MAX_SEGMENT_SIZE }
            val flags = (if (isContinued) OggPage.CONTINUED else 0) or (if (index == pages.lastIndex) lastPageFlags else 0)
            isContinued = page.last().second.length == OggPage.MAX_SEGMENT_SIZE
            page(flags,
                 if (endsPacket) 0L else OggPage.NO_GRANULE,
                 serial,
                 firstSequence + index,
                 lacing,
                 payload.toByteArray())
        }
    }

    // [page] with a new sequence number and the CRC to match. Everything else is unchanged.
    fun renumbered(page: OggPage,
                   sequence: Int): ByteArray {
        val bytes = page.bytes.copyOf()
        ByteBuffer.wrap(bytes).order(ByteOrder.LITTLE_ENDIAN).putInt(OggPage.SEQUENCE_OFFSET, sequence)
        return withCrc(bytes)
    }

    fun page(headerType: Int,
             granule: Long,
             serial: Int,
             sequence: Int,
             lacing: ByteArray,
             payload: ByteArray): ByteArray {
        val buffer = ByteBuffer.allocate(OggPage.HEADER_SIZE + lacing.size + payload.size).order(ByteOrder.LITTLE_ENDIAN)
        buffer.put(OggPage.CAPTURE_PATTERN.toByteArray(Charsets.US_ASCII))
              .put(VERSION)
              .put(headerType.toByte())
              .putLong(granule)
              .putInt(serial)
              .putInt(sequence)
              .putInt(0)
              .put(lacing.size.toByte())
              .put(lacing)
              .put(payload)
        return withCrc(buffer.array())
    }

    // A packet of n bytes takes n / 255 full segments and one shorter one, which is empty when n is a multiple of 255.
    private fun segmentsOf(packet: ByteArray): List<IntRange> {
        val fullSegments = packet.size / OggPage.MAX_SEGMENT_SIZE
        return (0..fullSegments).map { index ->
            val start = index * OggPage.MAX_SEGMENT_SIZE
            start until minOf(start + OggPage.MAX_SEGMENT_SIZE, packet.size)
        }
    }

    private val IntRange.length: Int
        get() = last - first + 1

    private fun withCrc(bytes: ByteArray): ByteArray {
        ByteBuffer.wrap(bytes).order(ByteOrder.LITTLE_ENDIAN).putInt(OggPage.CRC_OFFSET, OggCrc.ofPage(bytes))
        return bytes
    }

    // endregion Methods
}
