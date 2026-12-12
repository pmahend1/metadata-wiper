package com.prateekmahendrakar.metadatawiper.metadata.amr

import com.prateekmahendrakar.metadatawiper.metadata.io.BinaryReader

/*
 * Walks the frames of an AMR or AMR-WB file (RFC 4867 §5). Each frame starts with a one-byte
 * header whose frame type sets its length, so the walk stops at the first byte that isn't a
 * valid header: Android's extractor stops there too. A last frame cut short is still audio.
 */
class AmrFrameWalker(private val reader: BinaryReader,
                     isWideband: Boolean) {

    // region State

    // Frame lengths including the header, by frame type, as Android reads them; 0 marks the reserved types.
    private val frameLengths = if (isWideband) widebandFrameLengths else narrowbandFrameLengths

    private companion object {
        private val narrowbandFrameLengths = intArrayOf(13, 14, 16, 18, 20, 21, 27, 32, 6, 7, 6, 6, 0, 0, 0, 1)
        private val widebandFrameLengths = intArrayOf(18, 24, 33, 37, 41, 47, 51, 59, 61, 6, 0, 0, 0, 0, 1, 1)

        // The padding bits around the frame type and quality bit must be zero.
        const val PADDING_MASK = 0x83
        const val FRAME_TYPE_SHIFT = 3
        const val FRAME_TYPE_MASK = 0x0F
        const val READ_SIZE = 64 * 1024
    }

    // endregion State

    // region Methods

    // Where the audio that starts at [start] ends.
    fun audioEnd(start: Long): Long {
        var position = start
        var buffer = ByteArray(0)
        var bufferStart = start
        while (position < reader.size) {
            if (position - bufferStart >= buffer.size) {
                bufferStart = position
                reader.seek(position)
                buffer = reader.readBytes(minOf(reader.size - position, READ_SIZE.toLong()).toInt())
            }
            val header = buffer[(position - bufferStart).toInt()].toInt() and 0xFF
            val length = frameLengths[header shr FRAME_TYPE_SHIFT and FRAME_TYPE_MASK]
            if (header and PADDING_MASK != 0 || length == 0) {
                return position
            }
            position = minOf(position + length, reader.size)
        }
        return position
    }

    // endregion Methods
}
