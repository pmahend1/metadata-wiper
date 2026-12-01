package com.prateekmahendrakar.metadatawiper.metadata.wav

import com.prateekmahendrakar.metadatawiper.metadata.MalformedFileException
import com.prateekmahendrakar.metadatawiper.metadata.io.BinaryReader
import com.prateekmahendrakar.metadatawiper.metadata.io.FileSpan
import com.prateekmahendrakar.metadatawiper.metadata.riff.RiffChunk
import com.prateekmahendrakar.metadatawiper.metadata.riff.RiffChunkReader
import java.nio.ByteOrder

/*
 * Walks the top level of a WAV, RF64 or BW64 file. RF64 and BW64 put 0xFFFFFFFF in 32-bit size
 * fields and the real 64-bit sizes in a `ds64` chunk, which must come first. Recorders that are
 * killed mid-write leave a plain RIFF whose `data` size is 0 or 0xFFFFFFFF; that `data` chunk is
 * taken to run to the end of the file, which is what players do. A last chunk that's missing
 * its pad byte is accepted too. Anything else that runs past its parent is malformed.
 */
class WavChunkReader(private val reader: BinaryReader) {

    // region State

    private companion object {
        const val RIFF = "RIFF"
        const val RF64 = "RF64"
        const val BW64 = "BW64"
        const val WAVE = "WAVE"
        const val DS64 = "ds64"
        const val DATA = "data"
        const val PLACEHOLDER_SIZE = 0xFFFFFFFFL
        const val HEADER_SIZE = 12L
        const val RIFF_SIZE_OFFSET = 4L
        const val U32_SIZE = 4L
        const val U64_SIZE = 8L
        const val MAX_CHUNKS = 65536

        // RIFF size, data size and sample count, then the number of table entries.
        const val DS64_MIN_LENGTH = 28L
        const val DS64_TABLE_ENTRY_SIZE = 12L
    }

    // endregion State

    // region Methods

    fun read(): WavLayout {
        if (reader.size < HEADER_SIZE) {
            throw MalformedFileException("No room for a WAV header")
        }
        reader.seek(0)
        reader.byteOrder = ByteOrder.LITTLE_ENDIAN
        val id = reader.readAscii(RiffChunkReader.FOURCC_SIZE)
        val headerSize = reader.readU32()
        if (reader.readAscii(RiffChunkReader.FOURCC_SIZE) != WAVE || id !in setOf(RIFF, RF64, BW64)) {
            throw MalformedFileException("Not a WAVE file")
        }
        return if (id == RIFF) readRiff(headerSize) else readRf64(headerSize)
    }

    private fun readRiff(headerSize: Long): WavLayout {
        val declaredEnd = RiffChunkReader.CHUNK_HEADER_SIZE + headerSize
        val isPlaceholder = headerSize == PLACEHOLDER_SIZE || headerSize < RiffChunkReader.FOURCC_SIZE
        if (isPlaceholder == false && declaredEnd > reader.size) {
            throw MalformedFileException("RIFF header declares $headerSize bytes, but the file is shorter")
        }
        val walk = walk(if (isPlaceholder) reader.size else declaredEnd, sizes = null, declaredEnd = declaredEnd)
        val sizeField = if (isPlaceholder || walk.isOpenEnded) null else FileSpan(RIFF_SIZE_OFFSET, RIFF_SIZE_OFFSET + U32_SIZE)
        return WavLayout(walk.chunks, walk.end, walk.strayBytes, sizeField)
    }

    private fun readRf64(headerSize: Long): WavLayout {
        val ds64 = readDs64()
        val riffSize = if (headerSize == PLACEHOLDER_SIZE) ds64.riffSize else headerSize
        val end = RiffChunkReader.CHUNK_HEADER_SIZE + riffSize
        if (end > reader.size) {
            throw MalformedFileException("RF64 declares $riffSize bytes, but the file is shorter")
        }
        val walk = walk(end, ds64, declaredEnd = end)
        val sizeField = if (headerSize == PLACEHOLDER_SIZE) {
            FileSpan(ds64.riffSizeOffset, ds64.riffSizeOffset + U64_SIZE)
        } else {
            FileSpan(RIFF_SIZE_OFFSET, RIFF_SIZE_OFFSET + U32_SIZE)
        }
        return WavLayout(walk.chunks, walk.end, walk.strayBytes, sizeField)
    }

    private fun readDs64(): Ds64 {
        reader.seek(HEADER_SIZE)
        reader.requireRemaining(RiffChunkReader.CHUNK_HEADER_SIZE + DS64_MIN_LENGTH)
        val fourCc = reader.readAscii(RiffChunkReader.FOURCC_SIZE)
        val length = reader.readU32()
        if (fourCc != DS64 || length < DS64_MIN_LENGTH || length > reader.remaining) {
            throw MalformedFileException("RF64 doesn't start with a valid ds64 chunk")
        }
        val riffSizeOffset = reader.position
        val riffSize = reader.readU64()
        val dataSize = reader.readU64()
        reader.skip(U64_SIZE)
        val tableLength = reader.readU32()
        val sizes = mutableMapOf(DATA to dataSize)
        if (tableLength > (length - DS64_MIN_LENGTH) / DS64_TABLE_ENTRY_SIZE) {
            throw MalformedFileException("ds64 table runs past the end of its chunk")
        }
        repeat(tableLength.toInt()) {
            val tableFourCc = reader.readAscii(RiffChunkReader.FOURCC_SIZE)
            sizes[tableFourCc] = reader.readU64()
        }
        return Ds64(riffSizeOffset, riffSize, sizes)
    }

    private fun walk(end: Long,
                     sizes: Ds64?,
                     declaredEnd: Long): Walk {
        val chunks = mutableListOf<RiffChunk>()
        var walkEnd = end
        var position = HEADER_SIZE
        var isOpenEnded = false
        while (position < walkEnd) {
            if (walkEnd - position < RiffChunkReader.CHUNK_HEADER_SIZE) {
                return Walk(chunks, walkEnd, FileSpan(position, walkEnd), isOpenEnded)
            }
            if (chunks.size == MAX_CHUNKS) {
                throw MalformedFileException("WAV has more than $MAX_CHUNKS chunks")
            }
            reader.seek(position)
            val fourCc = reader.readAscii(RiffChunkReader.FOURCC_SIZE)
            val declaredSize = reader.readU32()
            val dataStart = reader.position

            var size = declaredSize
            if (sizes != null && declaredSize == PLACEHOLDER_SIZE) {
                size = sizes.sizes[fourCc] ?: throw MalformedFileException("ds64 has no size for '$fourCc'")
            }
            if (sizes == null && fourCc == DATA && isUnfinished(declaredSize, dataStart, declaredEnd)) {
                size = reader.size - dataStart
                walkEnd = reader.size
                isOpenEnded = true
            }

            var chunkEnd = dataStart + size + (size and 1)
            if (chunkEnd == walkEnd + 1 && size and 1 == 1L) {
                chunkEnd = walkEnd
            }
            if (chunkEnd > walkEnd) {
                throw MalformedFileException("WAV chunk '$fourCc' at offset $position runs past the end of the file")
            }
            chunks += RiffChunk(fourCc, position, dataStart, size, chunkEnd)
            position = chunkEnd
        }
        return Walk(chunks, walkEnd, null, isOpenEnded)
    }

    // A `data` size a recorder never filled in: the placeholder, or 0 where the RIFF says nothing follows but the file does.
    private fun isUnfinished(declaredSize: Long,
                             dataStart: Long,
                             declaredEnd: Long): Boolean {
        if (dataStart >= reader.size) {
            return false
        }
        return declaredSize == PLACEHOLDER_SIZE || (declaredSize == 0L && declaredEnd <= dataStart)
    }

    // endregion Methods

    // [riffSizeOffset] is where the 64-bit RIFF size is; [sizes] holds the data size and any table entries, by FourCC.
    private class Ds64(val riffSizeOffset: Long,
                       val riffSize: Long,
                       val sizes: Map<String, Long>)

    private class Walk(val chunks: List<RiffChunk>,
                       val end: Long,
                       val strayBytes: FileSpan?,
                       val isOpenEnded: Boolean)
}
