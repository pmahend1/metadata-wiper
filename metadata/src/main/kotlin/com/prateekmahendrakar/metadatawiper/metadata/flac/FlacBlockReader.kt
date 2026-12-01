package com.prateekmahendrakar.metadatawiper.metadata.flac

import com.prateekmahendrakar.metadatawiper.metadata.MalformedFileException
import com.prateekmahendrakar.metadatawiper.metadata.io.BinaryReader
import com.prateekmahendrakar.metadatawiper.metadata.io.FileSpan

/*
 * Reads the metadata blocks between `fLaC` and the first audio frame. Each block header holds
 * a last-block flag, a 7-bit type and a 24-bit length, and every length must fit in the file.
 * STREAMINFO must come first, and the audio must start with a frame sync code, so a wrong
 * length can't send the walk into the audio unnoticed.
 */
class FlacBlockReader(private val reader: BinaryReader) {

    // region State

    companion object {
        const val BLOCK_HEADER_SIZE = 4L
        const val STREAMINFO = 0
        const val PADDING = 1
        const val APPLICATION = 2
        const val SEEKTABLE = 3
        const val VORBIS_COMMENT = 4
        const val CUESHEET = 5
        const val PICTURE = 6
        const val MAX_BLOCKS = 1024

        private const val INVALID_TYPE = 127
        private const val STREAMINFO_LENGTH = 34L
        private const val LAST_BLOCK_FLAG = 0x80
        private const val TYPE_MASK = 0x7F
        private const val SIGNATURE = "fLaC"

        // 14 sync bits, a reserved zero, then the blocking strategy.
        private const val FRAME_SYNC = 0xFFF8
        private const val FRAME_SYNC_MASK = 0xFFFE

        // A block header, as read expects it.
        fun header(type: Int,
                   dataLength: Long,
                   isLast: Boolean): ByteArray {
            val flag = if (isLast) LAST_BLOCK_FLAG else 0
            return byteArrayOf((flag or type).toByte(), (dataLength shr 16).toByte(), (dataLength shr 8).toByte(), dataLength.toByte())
        }
    }

    // endregion State

    // region Methods

    // The blocks of the stream whose `fLaC` is at [start], in file order.
    fun read(start: Long): List<FlacBlock> {
        reader.seek(start)
        reader.requireRemaining(SIGNATURE.length.toLong())
        if (reader.readAscii(SIGNATURE.length) != SIGNATURE) {
            throw MalformedFileException("No FLAC signature at offset $start")
        }

        val blocks = mutableListOf<FlacBlock>()
        var position = start + SIGNATURE.length
        while (blocks.lastOrNull()?.isLast != true) {
            if (blocks.size == MAX_BLOCKS) {
                throw MalformedFileException("FLAC has more than $MAX_BLOCKS metadata blocks")
            }
            val block = readBlock(position)
            if (blocks.isEmpty() && (block.type != STREAMINFO || block.dataLength != STREAMINFO_LENGTH)) {
                throw MalformedFileException("FLAC doesn't start with a STREAMINFO block")
            }
            blocks += block
            position = block.span.end
        }
        requireFrameSync(position)
        return blocks
    }

    private fun readBlock(start: Long): FlacBlock {
        reader.seek(start)
        reader.requireRemaining(BLOCK_HEADER_SIZE)
        val flags = reader.readU8()
        val length = (reader.readU8().toLong() shl 16) or (reader.readU8().toLong() shl 8) or reader.readU8().toLong()
        val type = flags and TYPE_MASK
        if (type == INVALID_TYPE) {
            throw MalformedFileException("FLAC block at offset $start has the invalid type $INVALID_TYPE")
        }
        if (length > reader.remaining) {
            throw MalformedFileException("FLAC block at offset $start runs past the end of the file")
        }
        return FlacBlock(type, FileSpan(start, start + BLOCK_HEADER_SIZE + length), isLast = flags and LAST_BLOCK_FLAG != 0)
    }

    private fun requireFrameSync(position: Long) {
        reader.seek(position)
        if (reader.remaining < 2 || reader.readU16() and FRAME_SYNC_MASK != FRAME_SYNC) {
            throw MalformedFileException("No FLAC audio frame after the metadata blocks, at offset $position")
        }
    }

    // endregion Methods
}
