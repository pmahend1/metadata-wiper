package com.prateekmahendrakar.metadatawiper.metadata.heif

import com.prateekmahendrakar.metadatawiper.metadata.MalformedFileException
import com.prateekmahendrakar.metadatawiper.metadata.io.BinaryReader
import com.prateekmahendrakar.metadatawiper.metadata.io.ByteArrayChannel
import com.prateekmahendrakar.metadatawiper.metadata.isobmff.BoxReader
import com.prateekmahendrakar.metadatawiper.metadata.isobmff.TestBoxes.ascii
import com.prateekmahendrakar.metadatawiper.metadata.isobmff.TestBoxes.box
import com.prateekmahendrakar.metadatawiper.metadata.isobmff.TestBoxes.cString
import com.prateekmahendrakar.metadatawiper.metadata.isobmff.TestBoxes.fullBox
import com.prateekmahendrakar.metadatawiper.metadata.isobmff.TestBoxes.u16
import com.prateekmahendrakar.metadatawiper.metadata.isobmff.TestBoxes.u32
import com.prateekmahendrakar.metadatawiper.metadata.isobmff.TestBoxes.u8
import org.junit.Assert.assertEquals
import org.junit.Assert.assertThrows
import org.junit.Assert.assertTrue
import org.junit.Test

class HeifMetaReaderTest {

    // region State

    private val pictureHandler = handler("pict")

    // endregion State

    // region Methods

    @Test
    fun readsAMetaBoxWithOnlyAHandler() {
        val meta = read(pictureHandler, box("iprp"))
        assertEquals(HeifMeta(meta.children, emptyList(), emptyMap(), emptyList(), emptyList(), emptyList(), null), meta)
    }

    // Item lists past 65,535 entries count in 32 bits, as do item IDs in version 3 entries and version 1 references.
    @Test
    fun readsThirtyTwoBitCountsAndIds() {
        val iinf = fullBox("iinf", 1, 0, u32(1), fullBox("infe", 3, 0, u32(0x10001), u16(0), ascii("Exif"), cString("")))
        val iref = fullBox("iref", 1, 0, box("cdsc", u32(0x10001), u16(1), u32(1)))
        val meta = read(pictureHandler, iinf, iref)

        assertEquals(listOf(0x10001L to "Exif"), meta.items.map { it.id to it.type })
        assertEquals(listOf(HeifReference("cdsc", 0x10001, listOf(1L))), meta.references)
    }

    @Test
    fun readsLargePropertyIndexes() {
        val ipma = fullBox("ipma", 0, 1, u32(1), u16(1), u8(1), u16(0x8102))
        val associations = read(pictureHandler, box("iprp", box("ipco"), ipma)).associations
        assertEquals(listOf(HeifPropertyAssociation(1, 0x102, isEssential = true, flagOffset = 80, flagByte = 0x81)), associations)
    }

    @Test
    fun rejectsDamagedMetaBoxes() {
        // The padding after each case gives a read that overruns its box something to read, so it fails on the box, not the file.
        val padding = box("free", ByteArray(32))
        val cases = mapOf("has no handler" to listOf(iinf()),
                          "isn't for a picture" to listOf(handler("vide")),
                          "where one is allowed" to listOf(pictureHandler, pictureHandler),
                          "handler box is too short" to listOf(fullBox("hdlr", 0, 0, u32(0))),
                          "version 1 isn't supported" to listOf(pictureHandler, iinf(fullBox("infe", 1, 0, u16(1), u16(0)))),
                          "color property" to listOf(pictureHandler, box("iprp", box("ipco", box("colr", u16(0))))),
                          "is too large" to listOf(pictureHandler, iinf(fullBox("infe", 2, 0, u16(1), u16(0), ascii("hvc1"), ByteArray(70_000)))),
                          "'infe' box at offset" to listOf(pictureHandler, iinf(fullBox("infe", 2, 0, u16(1)), padding)),
                          "'dimg' box at offset" to listOf(pictureHandler, fullBox("iref", 0, 0, box("dimg", u16(1), u16(5), u16(2))), padding))
        for ([message, children] in cases) {
            val failure = assertThrows(message, MalformedFileException::class.java) { read(*children.toTypedArray()) }
            assertTrue("$message: ${failure.message}", failure.message!!.contains(message))
        }
    }

    private fun handler(type: String) = fullBox("hdlr", 0, 0, u32(0), ascii(type), ByteArray(12), cString(""))

    private fun iinf(vararg entries: ByteArray) = fullBox("iinf", 0, 0, u16(entries.size), *entries)

    private fun read(vararg children: ByteArray): HeifMeta {
        val meta = fullBox("meta", 0, 0, *children)
        val reader = BinaryReader(ByteArrayChannel(meta))
        val boxReader = BoxReader(reader)
        return HeifMetaReader(reader, boxReader).read(boxReader.read(0, meta.size.toLong()).single())
    }

    // endregion Methods
}
