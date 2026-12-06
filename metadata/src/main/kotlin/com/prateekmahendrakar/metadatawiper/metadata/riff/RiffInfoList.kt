package com.prateekmahendrakar.metadatawiper.metadata.riff

import com.prateekmahendrakar.metadatawiper.metadata.MalformedFileException
import com.prateekmahendrakar.metadatawiper.metadata.MetadataCategory
import com.prateekmahendrakar.metadatawiper.metadata.MetadataItem
import com.prateekmahendrakar.metadatawiper.metadata.MetadataLabel
import com.prateekmahendrakar.metadatawiper.metadata.io.BinaryReader
import com.prateekmahendrakar.metadatawiper.metadata.io.BlankedRange
import com.prateekmahendrakar.metadatawiper.metadata.io.FileSpan
import java.io.ByteArrayOutputStream
import java.nio.ByteBuffer
import java.nio.ByteOrder

/*
 * A RIFF `LIST INFO`, as AVI and WAV write it: one zero-terminated text chunk per field, named by
 * its FourCC. Title, artist, album, genre and track say what the file is, and they're reported
 * as MediaInfo when the caller can keep them. A list that can't be parsed is reported whole.
 */
class RiffInfoList(private val reader: BinaryReader,
                   private val riff: RiffChunkReader) {

    // region State

    private val dates = MetadataCategory.DateTime
    private val people = MetadataCategory.People
    private val software = MetadataCategory.Software
    private val other = MetadataCategory.Other

    // IPRD is the product, which music files use for the album. ffmpeg writes the track number as IPRT or ITRK.
    private val mediaInfoTags = mapOf("INAM" to (other to MetadataLabel.TITLE),
                                      "IART" to (people to MetadataLabel.ARTIST),
                                      "IPRD" to (other to MetadataLabel.ALBUM),
                                      "IGNR" to (other to MetadataLabel.GENRE),
                                      "IPRT" to (other to MetadataLabel.TRACK_NUMBER),
                                      "ITRK" to (other to MetadataLabel.TRACK_NUMBER))

    // Unlisted chunks keep their FourCC as the label.
    private val infoTags = mapOf("ICOP" to (people to MetadataLabel.COPYRIGHT),
                                 "ICRD" to (dates to MetadataLabel.CREATION_TIME),
                                 "ISFT" to (software to MetadataLabel.SOFTWARE),
                                 "ICMT" to (other to MetadataLabel.COMMENT),
                                 "ISBJ" to (other to MetadataLabel.IMAGE_DESCRIPTION_PROPERTY)) + mediaInfoTags

    // Engineer, technician, commissioned by, starring, director, producer, production designer, editor, distributed by.
    private val peopleInfoTags = setOf("IENG", "ITCH", "ICMS", "ISTR", "IDIR", "IPRO", "IPDS", "IEDT", "IDST")

    private companion object {
        const val INFO = "INFO"
        const val JUNK = "JUNK"

        // Display only, and the most a kept value may hold: a title is a line, and a longer one is more likely hiding something.
        const val MAX_TEXT_SIZE = 1024
    }

    // endregion State

    // region Methods

    // [keepsMediaInfo] when the list's song info can be kept, which only the caller decides.
    fun read(info: RiffChunk,
             keepsMediaInfo: Boolean = false): List<MetadataItem> {
        val children = try {
            riff.children(info)
        } catch (_: MalformedFileException) {
            return listOf(MetadataItem(other, MetadataLabel.TAGS, byteSize = info.dataLength))
        }
        return children.mapNotNull { child ->
            val value = text(child)
            if (value.isEmpty()) {
                return@mapNotNull null
            }
            val [category, label] = tag(child.fourCc)
            val isKept = keepsMediaInfo && isMediaInfo(child)
            MetadataItem(if (isKept) MetadataCategory.MediaInfo else category, label, value, child.dataLength)
        }
    }

    /*
     * The list rewritten in place with only its song and movie info, each value up to its first
     * zero, then a `JUNK` chunk of zeros to its old end, so nothing after it moves. A gap too
     * small for a chunk header lengthens the last value with zeros instead, where readers stop.
     * Null when nothing in it is kept, or it can't be parsed.
     */
    fun rebuild(info: RiffChunk): BlankedRange? {
        val kept = keptValues(info)
        if (kept.isEmpty()) {
            return null
        }

        val length = info.end - info.start
        val usedLength = RiffChunkReader.CHUNK_HEADER_SIZE + RiffChunkReader.FOURCC_SIZE + kept.sumOf { chunkLength(it.second, 0) }
        val spare = length - usedLength
        if (spare < 0 || spare % 2 == 1L) {
            return null
        }
        val lengthensLastValue = spare in 1 until RiffChunkReader.CHUNK_HEADER_SIZE

        val output = ByteArrayOutputStream()
        output.write(header(RiffChunkReader.LIST, info.dataLength))
        output.write(INFO.toByteArray(Charsets.US_ASCII))
        for ([index, chunk] in kept.withIndex()) {
            val extra = if (lengthensLastValue && index == kept.lastIndex) spare.toInt() else 0
            writeChunk(output, chunk.first, chunk.second, extra)
        }
        if (spare >= RiffChunkReader.CHUNK_HEADER_SIZE) {
            output.write(header(JUNK, spare - RiffChunkReader.CHUNK_HEADER_SIZE))
        }
        return BlankedRange(FileSpan(info.start, info.end), output.toByteArray())
    }

    /*
     * A new list with only the song and movie info, for containers that can cut chunks rather
     * than blank them (WAV). Null when nothing in it is kept, it can't be parsed, or the new list
     * would be longer than the old one: a cleaned file may never be larger than the original.
     */
    fun rewrite(info: RiffChunk): ByteArray? {
        val kept = keptValues(info)
        if (kept.isEmpty()) {
            return null
        }
        val output = ByteArrayOutputStream()
        val dataLength = RiffChunkReader.FOURCC_SIZE + kept.sumOf { chunkLength(it.second, 0) }
        output.write(header(RiffChunkReader.LIST, dataLength))
        output.write(INFO.toByteArray(Charsets.US_ASCII))
        for ([fourCc, text] in kept) {
            writeChunk(output, fourCc, text, 0)
        }
        return output.toByteArray().takeIf { it.size <= info.end - info.start }
    }

    // FourCC and text of each value that's kept, in file order; empty when the list can't be parsed.
    private fun keptValues(info: RiffChunk): List<Pair<String, ByteArray>> {
        return try {
            riff.children(info).filter { isMediaInfo(it) }.map { it.fourCc to rawText(it) }
        } catch (_: MalformedFileException) {
            emptyList()
        }
    }

    private fun isMediaInfo(chunk: RiffChunk): Boolean {
        return chunk.fourCc in mediaInfoTags && chunk.dataLength <= MAX_TEXT_SIZE && text(chunk).isEmpty() == false
    }

    private fun tag(fourCc: String): Pair<MetadataCategory, String> {
        val known = infoTags[fourCc]
        if (known != null) {
            return known
        }
        return (if (fourCc in peopleInfoTags) people else other) to fourCc.trim()
    }

    // A chunk holding [text], a zero and [extra] more, padded to an even length.
    private fun chunkLength(text: ByteArray,
                            extra: Int): Long {
        val dataLength = text.size + 1L + extra
        return RiffChunkReader.CHUNK_HEADER_SIZE + dataLength + (dataLength and 1)
    }

    private fun writeChunk(output: ByteArrayOutputStream,
                           fourCc: String,
                           text: ByteArray,
                           extra: Int) {
        val dataLength = text.size + 1L + extra
        output.write(header(fourCc, dataLength))
        output.write(text)
        output.write(ByteArray((1 + extra + (dataLength and 1)).toInt()))
    }

    private fun header(fourCc: String,
                       dataLength: Long): ByteArray {
        return ByteBuffer.allocate(RiffChunkReader.CHUNK_HEADER_SIZE.toInt())
                         .order(ByteOrder.LITTLE_ENDIAN)
                         .put(fourCc.toByteArray(Charsets.US_ASCII))
                         .putInt(dataLength.toInt())
                         .array()
    }

    // The value's bytes up to its first zero; anything after that is left over from an earlier one.
    private fun rawText(chunk: RiffChunk): ByteArray {
        reader.seek(chunk.dataStart)
        val bytes = reader.readBytes(minOf(chunk.dataLength, MAX_TEXT_SIZE.toLong()).toInt())
        val length = bytes.indexOf(0).let { if (it == -1) bytes.size else it }
        return bytes.copyOf(length)
    }

    private fun text(chunk: RiffChunk): String = String(rawText(chunk), Charsets.UTF_8).trim()

    // endregion Methods
}
