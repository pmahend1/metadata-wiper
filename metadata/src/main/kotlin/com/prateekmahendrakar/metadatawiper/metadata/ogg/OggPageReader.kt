package com.prateekmahendrakar.metadatawiper.metadata.ogg

import com.prateekmahendrakar.metadatawiper.metadata.MalformedFileException
import com.prateekmahendrakar.metadatawiper.metadata.io.BinaryReader
import java.nio.ByteBuffer
import java.nio.ByteOrder

/*
 * Reads whole Ogg pages and checks each one's CRC. A page that fails its check fails the
 * file as malformed: rewriting it would give it a valid CRC and hide the damage. A page
 * that runs past the end of the file is cut off, not damaged, and reads as no page.
 */
class OggPageReader(private val reader: BinaryReader) {

    // region State

    private companion object {
        const val VERSION = 0
    }

    // endregion State

    // region Methods

    // The page at [position], or null when no page starts there or the file ends inside it.
    fun read(position: Long): OggPage? {
        reader.seek(position)
        if (reader.remaining < OggPage.HEADER_SIZE || reader.readAscii(OggPage.CAPTURE_PATTERN.length) != OggPage.CAPTURE_PATTERN) {
            return null
        }
        reader.seek(position + OggPage.SEGMENT_COUNT_OFFSET)
        val segmentCount = reader.readU8()
        if (reader.remaining < segmentCount) {
            return null
        }
        val payloadLength = reader.readBytes(segmentCount).sumOf { it.toInt() and 0xFF }
        if (reader.remaining < payloadLength) {
            return null
        }

        reader.seek(position)
        val page = OggPage(position, reader.readBytes(OggPage.HEADER_SIZE + segmentCount + payloadLength))
        if (page.bytes[OggPage.VERSION_OFFSET].toInt() != VERSION) {
            throw MalformedFileException("Ogg page at offset $position has an unknown version")
        }
        if (storedCrc(page) != OggCrc.ofPage(page.bytes)) {
            throw MalformedFileException("Ogg page at offset $position fails its CRC check")
        }
        return page
    }

    private fun storedCrc(page: OggPage): Int = ByteBuffer.wrap(page.bytes).order(ByteOrder.LITTLE_ENDIAN).getInt(OggPage.CRC_OFFSET)

    // endregion Methods
}

