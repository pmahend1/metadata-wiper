package com.prateekmahendrakar.metadatawiper.metadata.nal

import com.prateekmahendrakar.metadatawiper.metadata.MalformedFileException
import com.prateekmahendrakar.metadatawiper.metadata.io.BinaryReader
import com.prateekmahendrakar.metadatawiper.metadata.io.FileSpan

/*
 * Walks the NAL units of MP4 video samples, where each unit is preceded by its length in
 * [lengthSize] bytes (from `avcC`/`hvcC`). A chunk's samples are contiguous, so a chunk is one
 * run of units that must end exactly at the chunk's end. Only SEI units are read whole; for the
 * rest just the length and header are, so the pass costs a few bytes per unit, not per sample.
 * A HEIF picture can be split into several pieces, which are walked as one run.
 */
class LengthPrefixedNalScanner(private val reader: BinaryReader,
                               private val codec: VideoCodec,
                               private val lengthSize: Int,
                               private val blanker: SeiBlanker) {

    // region State

    companion object {
        val lengthSizes = setOf(1, 2, 4)

        // MDPM is a few hundred bytes and x264's settings a few thousand; a larger SEI unit isn't worth holding in memory.
        const val MAX_SEI_SIZE = 1024 * 1024
    }

    // endregion State

    init {
        require(lengthSize in lengthSizes) { "NAL length size $lengthSize" }
    }

    // region Methods

    fun scan(chunk: FileSpan) = scan(listOf(chunk))

    // Positions count from the start of the first piece.
    fun scan(pieces: List<FileSpan>) {
        val end = pieces.sumOf { it.length }
        var position = 0L
        while (position < end) {
            if (end - position < lengthSize) {
                throw MalformedFileException("NAL unit length runs past its sample at offset ${pieces.first().start}")
            }
            val length = read(pieces, position, lengthSize).fold(0L) { value, byte -> (value shl 8) or (byte.toLong() and 0xFF) }
            position += lengthSize
            if (length > end - position) {
                throw MalformedFileException("NAL unit of $length bytes runs past its sample at offset ${pieces.first().start}")
            }
            if (length >= codec.headerSize) {
                scanUnit(pieces, position, length)
            }
            position += length
        }
    }

    private fun scanUnit(pieces: List<FileSpan>,
                         start: Long,
                         length: Long) {
        if (codec.isSei(read(pieces, start, 1).single().toInt() and 0xFF) == false) {
            return
        }
        if (length > MAX_SEI_SIZE) {
            throw MalformedFileException("SEI unit of $length bytes in the sample at offset ${pieces.first().start}")
        }
        blanker.blank(codec, NalUnit(read(pieces, start, length.toInt()), FileSpan.slice(pieces, start, start + length)))
    }

    private fun read(pieces: List<FileSpan>,
                     start: Long,
                     count: Int): ByteArray {
        val spans = FileSpan.slice(pieces, start, start + count)
        return spans.fold(ByteArray(0)) { all, span ->
            reader.seek(span.start)
            val bytes = reader.readBytes(span.length.toInt())
            if (all.isEmpty()) bytes else all + bytes
        }
    }

    // endregion Methods
}
