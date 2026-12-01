package com.prateekmahendrakar.metadatawiper.metadata.ogg

import com.prateekmahendrakar.metadatawiper.metadata.io.FileSpan
import java.nio.ByteBuffer
import java.nio.ByteOrder

/*
 * One Ogg page as stored at [start]: a 27-byte header, a lacing table of one byte per
 * segment, then the payload. A segment shorter than 255 bytes ends a packet, so a page whose
 * last lacing value is 255 leaves its last packet open for the next page.
 */
class OggPage(val start: Long,
              val bytes: ByteArray) {

    // region State

    private val header = ByteBuffer.wrap(bytes).order(ByteOrder.LITTLE_ENDIAN)

    val span: FileSpan
        get() = FileSpan(start, start + bytes.size)

    val headerType: Int
        get() = bytes[HEADER_TYPE_OFFSET].toInt() and 0xFF

    val granule: Long
        get() = header.getLong(GRANULE_OFFSET)

    val serial: Int
        get() = header.getInt(SERIAL_OFFSET)

    val sequence: Int
        get() = header.getInt(SEQUENCE_OFFSET)

    val segmentCount: Int
        get() = bytes[SEGMENT_COUNT_OFFSET].toInt() and 0xFF

    val payloadOffset: Int
        get() = HEADER_SIZE + segmentCount

    val isContinued: Boolean
        get() = headerType and CONTINUED != 0

    val isBeginning: Boolean
        get() = headerType and BEGINNING_OF_STREAM != 0

    val isEnd: Boolean
        get() = headerType and END_OF_STREAM != 0

    companion object {
        const val CAPTURE_PATTERN = "OggS"
        const val HEADER_SIZE = 27
        const val MAX_SEGMENTS = 255
        const val MAX_SEGMENT_SIZE = 255

        const val CONTINUED = 0x01
        const val BEGINNING_OF_STREAM = 0x02
        const val END_OF_STREAM = 0x04

        // A page on which no packet ends has no position of its own.
        const val NO_GRANULE = -1L

        const val VERSION_OFFSET = 4
        const val HEADER_TYPE_OFFSET = 5
        const val GRANULE_OFFSET = 6
        const val SERIAL_OFFSET = 14
        const val SEQUENCE_OFFSET = 18
        const val CRC_OFFSET = 22
        const val SEGMENT_COUNT_OFFSET = 26
    }

    // endregion State

    // region Methods

    fun lacing(segment: Int): Int = bytes[HEADER_SIZE + segment].toInt() and 0xFF

    // endregion Methods
}
