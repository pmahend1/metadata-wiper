package com.prateekmahendrakar.metadatawiper.metadata.movie

import com.prateekmahendrakar.metadatawiper.metadata.io.BinaryReader
import com.prateekmahendrakar.metadatawiper.metadata.isobmff.Box
import com.prateekmahendrakar.metadatawiper.metadata.isobmff.BoxReader
import java.nio.ByteOrder

/*
 * The boxes inside a video sample entry, which follow its fixed fields (ISO 14496-12). They're
 * read one at a time up to the first that doesn't add up, because QuickTime can end an entry
 * with a 4-byte terminator that isn't a box.
 */
class VisualSampleEntryReader(private val reader: BinaryReader,
                              private val boxReader: BoxReader) {

    // region State

    private companion object {
        const val FIXED_FIELDS_SIZE = 78L
        const val BOX_HEADER_SIZE = 8L
    }

    // endregion State

    // region Methods

    fun children(entry: Box): List<Box> {
        val children = mutableListOf<Box>()
        var position = entry.dataStart + FIXED_FIELDS_SIZE
        reader.byteOrder = ByteOrder.BIG_ENDIAN
        while (position + BOX_HEADER_SIZE <= entry.end) {
            reader.seek(position)
            val size = reader.readU32()
            if (size < BOX_HEADER_SIZE || size > entry.end - position) {
                break
            }
            children += boxReader.read(position, position + size)
            position += size
        }
        return children
    }

    // endregion Methods
}
