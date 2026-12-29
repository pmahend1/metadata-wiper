package com.prateekmahendrakar.metadatawiper.metadata.flac

import com.prateekmahendrakar.metadatawiper.metadata.io.BinaryReader
import com.prateekmahendrakar.metadatawiper.metadata.io.FileSpan

/*
 * Finds data after a FLAC file's last frame. Frames don't store their length, but each ends in a
 * CRC-16 over all of it, so a run of bytes from a frame header with a CRC-16 of zero ends exactly
 * where the frame does. That holds at the end of a file with nothing extra. Otherwise the last
 * frame ends at the one place that fits. When no place or several fit, the end isn't known.
 */
class FlacAudioEnd(private val reader: BinaryReader) {

    // region State

    // What follows the last frame, or null when nothing does.
    var extra: FileSpan? = null
        private set

    // False when [extra] is only a guess at where the audio ends, so it mustn't be cut.
    var isCertain = true
        private set

    private companion object {
        // Holds several of the largest frames encoders write.
        const val WINDOW_SIZE = 1024 * 1024L

        // Nearly always the last one is right, but audio can look like a header by chance.
        const val MAX_HEADERS_TRIED = 8

        const val SYNC_BYTE = 0xFF
        const val SECOND_BYTE = 0xF8
        const val SECOND_BYTE_MASK = 0xFE
        const val FIXED_HEADER_SIZE = 4
        const val MAX_NUMBER_SIZE = 7

        private val crc8 = IntArray(256) { value -> (0 until 8).fold(value) { crc, _ -> if (crc and 0x80 != 0) (crc shl 1 xor 0x07) and 0xFF else crc shl 1 } }
        private val crc16 = IntArray(256) { value ->
            (0 until 8).fold(value shl 8) { crc, _ -> if (crc and 0x8000 != 0) (crc shl 1 xor 0x8005) and 0xFFFF else crc shl 1 }
        }
    }

    // endregion State

    // region Methods

    // [audio] starts at the first frame and ends at the file's trailing tags, or its end.
    fun find(audio: FileSpan) {
        val start = maxOf(audio.start, audio.end - WINDOW_SIZE)
        reader.seek(start)
        val bytes = reader.readBytes((audio.end - start).toInt())
        val headers = bytes.indices.reversed().asSequence().filter { headerEnd(bytes, it) != null }.take(MAX_HEADERS_TRIED).toList()
        val ends = headers.associateWith { frameEnds(bytes, it) }
        if (ends.values.any { bytes.size in it }) {
            return
        }

        val found = headers.firstOrNull()?.let { ends.getValue(it) }.orEmpty()
        isCertain = found.size == 1
        extra = FileSpan(start + (found.firstOrNull() ?: headers.firstOrNull() ?: 0), audio.end)
    }

    // Everywhere the CRC-16 from [header] on comes out as zero.
    private fun frameEnds(bytes: ByteArray,
                          header: Int): List<Int> {
        val ends = mutableListOf<Int>()
        val headerEnd = headerEnd(bytes, header) ?: return ends
        var crc = 0
        for (index in header until bytes.size) {
            crc = ((crc shl 8) and 0xFFFF) xor crc16[(crc shr 8) xor (bytes[index].toInt() and 0xFF)]
            if (crc == 0 && index >= headerEnd) {
                ends += index + 1
            }
        }
        return ends
    }

    // Where a valid frame header starting at [start] ends, or null when there isn't one.
    private fun headerEnd(bytes: ByteArray,
                          start: Int): Int? {
        fun byte(offset: Int): Int = bytes[start + offset].toInt() and 0xFF

        if (byte(0) != SYNC_BYTE || start + FIXED_HEADER_SIZE >= bytes.size || byte(1) and SECOND_BYTE_MASK != SECOND_BYTE) {
            return null
        }
        // The frame or sample number is coded like UTF-8, whose first byte says how long it is.
        val numberSize = maxOf(1, Integer.numberOfLeadingZeros(byte(FIXED_HEADER_SIZE).inv() shl 24))
        val blockSizeBytes = when (byte(2) shr 4) {
            6 -> 1
            7 -> 2
            else -> 0
        }
        val sampleRateBytes = when (byte(2) and 0x0F) {
            12 -> 1
            13, 14 -> 2
            else -> 0
        }
        val crcOffset = FIXED_HEADER_SIZE + numberSize + blockSizeBytes + sampleRateBytes
        if (numberSize > MAX_NUMBER_SIZE || start + crcOffset >= bytes.size) {
            return null
        }
        val crc = (0 until crcOffset).fold(0) { value, offset -> crc8[value xor byte(offset)] }
        return if (crc == byte(crcOffset)) start + crcOffset + 1 else null
    }

    // endregion Methods
}
