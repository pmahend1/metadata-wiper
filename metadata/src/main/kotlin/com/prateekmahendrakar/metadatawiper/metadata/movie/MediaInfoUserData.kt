package com.prateekmahendrakar.metadatawiper.metadata.movie

import com.prateekmahendrakar.metadatawiper.metadata.MalformedFileException
import com.prateekmahendrakar.metadatawiper.metadata.StripOptions
import com.prateekmahendrakar.metadatawiper.metadata.io.BinaryReader
import com.prateekmahendrakar.metadatawiper.metadata.isobmff.Box
import com.prateekmahendrakar.metadatawiper.metadata.isobmff.BoxReader
import java.io.ByteArrayOutputStream
import java.nio.ByteBuffer

/*
 * The movie's `udta` rebuilt to hold only its song info, for "keep song and movie info".
 * Nothing in a movie file may move, so the new box is exactly as long as the old one:
 * `udta` › `meta` (its header and `hdlr` copied) › `ilst` with the kept entries, then a
 * `free` box of zeros for the rest. Up to 7 spare bytes don't make a box, so they lengthen
 * `hdlr` instead, whose name readers stop at the first zero.
 */
class MediaInfoUserData(private val reader: BinaryReader,
                        private val boxReader: BoxReader,
                        private val metadataReader: MovieMetadataReader) {

    // region State

    private companion object {
        const val BOX_HEADER_SIZE = 8
        const val MAX_HANDLER_SIZE = 4096L
        const val FREE = "free"
        const val META = "meta"
        const val ILST = "ilst"
    }

    // endregion State

    // region Methods

    // The bytes to write over [udta], as long as it is; null when nothing in it is kept or the kept entries don't fit.
    fun rebuild(udta: Box,
                options: StripOptions): ByteArray? {
        return try {
            build(udta, options)
        } catch (_: MalformedFileException) {
            null
        }
    }

    private fun build(udta: Box,
                      options: StripOptions): ByteArray? {
        val length = udta.end - udta.start
        if (udta.dataStart - udta.start != BOX_HEADER_SIZE.toLong()) {
            return null
        }
        val meta = metadataReader.userDataChildren(udta).firstOrNull { it.type == META } ?: return null
        if (meta.headerEnd - meta.start != BOX_HEADER_SIZE.toLong()) {
            return null
        }
        val itemList = metadataReader.itemList(meta) ?: return null
        val handlerLength = itemList.handler.end - itemList.handler.start
        if (itemList.handler.dataStart - itemList.handler.start != BOX_HEADER_SIZE.toLong() || handlerLength > MAX_HANDLER_SIZE) {
            return null
        }

        val entries = ByteArrayOutputStream()
        for (entry in boxReader.readChildren(itemList.list)) {
            metadataReader.keptEntry(entry, options)?.let { entries.write(it) }
        }
        if (entries.size() == 0) {
            return null
        }

        val metaHeader = bytes(meta.start + 4, itemList.childrenStart)
        var handler = bytes(itemList.handler.start, itemList.handler.end)
        val listLength = BOX_HEADER_SIZE + entries.size().toLong()
        val usedLength = BOX_HEADER_SIZE + 4 + metaHeader.size + handler.size + listLength
        val spare = length - usedLength
        if (spare < 0) {
            return null
        }
        if (spare in 1 until BOX_HEADER_SIZE) {
            handler = u32(handler.size + spare) + handler.copyOfRange(4, handler.size) + ByteArray(spare.toInt())
        }

        val output = ByteArrayOutputStream()
        output.write(u32(length))
        output.write("udta".toByteArray(Charsets.US_ASCII))
        output.write(u32(4L + metaHeader.size + handler.size + listLength))
        output.write(metaHeader)
        output.write(handler)
        output.write(u32(listLength))
        output.write(ILST.toByteArray(Charsets.US_ASCII))
        entries.writeTo(output)
        if (spare >= BOX_HEADER_SIZE) {
            output.write(u32(spare))
            output.write(FREE.toByteArray(Charsets.US_ASCII))
        }
        return output.toByteArray()
    }

    private fun bytes(start: Long,
                      end: Long): ByteArray {
        reader.seek(start)
        return reader.readBytes((end - start).toInt())
    }

    private fun u32(value: Long): ByteArray = ByteBuffer.allocate(4).putInt(value.toInt()).array()

    // endregion Methods
}
