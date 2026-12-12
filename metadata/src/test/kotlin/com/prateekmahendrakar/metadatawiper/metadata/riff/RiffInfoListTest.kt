package com.prateekmahendrakar.metadatawiper.metadata.riff

import com.prateekmahendrakar.metadatawiper.metadata.MetadataCategory
import com.prateekmahendrakar.metadatawiper.metadata.MetadataItem
import com.prateekmahendrakar.metadatawiper.metadata.MetadataLabel
import com.prateekmahendrakar.metadatawiper.metadata.io.BinaryReader
import com.prateekmahendrakar.metadatawiper.metadata.io.ByteArrayChannel
import com.prateekmahendrakar.metadatawiper.metadata.riff.RiffBuilder.ascii
import com.prateekmahendrakar.metadatawiper.metadata.riff.RiffBuilder.chunk
import com.prateekmahendrakar.metadatawiper.metadata.riff.RiffBuilder.list
import com.prateekmahendrakar.metadatawiper.metadata.riff.RiffBuilder.text
import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.ByteArrayOutputStream
import java.nio.ByteOrder

class RiffInfoListTest {

    // region State

    private val songInfo = listOf(chunk("INAM", text("Fixture Song")),
                                  chunk("IART", text("Jane Band")),
                                  chunk("IPRD", text("Fixture Album")),
                                  chunk("IGNR", text("Folk")),
                                  chunk("ITRK", text("3")))

    // endregion State

    // region Methods

    @Test
    fun readsSongInfoAsMediaInfoOnlyWhenItCanBeKept() {
        val info = list("INFO", *(songInfo + chunk("ICRD", text("2026-09-12"))).toTypedArray())

        val kept = read(info, keepsMediaInfo = true)
        assertEquals(listOf(MetadataLabel.TITLE, MetadataLabel.ARTIST, MetadataLabel.ALBUM, MetadataLabel.GENRE, MetadataLabel.TRACK_NUMBER),
                     kept.filter { it.category == MetadataCategory.MediaInfo }.map { it.label })
        assertTrue(kept.contains(MetadataItem(MetadataCategory.DateTime, MetadataLabel.CREATION_TIME, "2026-09-12", 11)))

        val removed = read(info, keepsMediaInfo = false)
        assertTrue(removed.none { it.category == MetadataCategory.MediaInfo })
        assertTrue(removed.contains(MetadataItem(MetadataCategory.People, MetadataLabel.ARTIST, "Jane Band", 10)))
        assertTrue(removed.contains(MetadataItem(MetadataCategory.Other, MetadataLabel.ALBUM, "Fixture Album", 14)))
    }

    // A kept value shrinks to its text and one zero, so leftover bytes after it walk the gap through 0, 2, 4, 6, 8 and beyond.
    @Test
    fun rebuildsInPlaceForEveryGap() {
        for (leftover in 0..12) {
            val title = chunk("INAM", "Fixture Song".toByteArray() + 0 + ByteArray(leftover) { 'x'.code.toByte() })
            val info = list("INFO", title, *songInfo.drop(1).toTypedArray())

            val output = rebuild(info)!!

            assertEquals("leftover $leftover", info.size, output.size)
            val children = children(output)
            assertEquals("leftover $leftover", listOf("INAM", "IART", "IPRD", "IGNR", "ITRK"), children.map { it.fourCc }.filter { it != "JUNK" })
            assertEquals("leftover $leftover",
                         read(info, keepsMediaInfo = true).map { it.label to it.detail },
                         read(output, keepsMediaInfo = true).map { it.label to it.detail })
            assertEquals("leftover $leftover", -1, String(output, Charsets.ISO_8859_1).indexOf("xx"))
            assertArrayEquals("leftover $leftover", output, rebuild(output))
        }
    }

    @Test
    fun replacesRemovedChunksWithJunk() {
        val info = list("INFO", chunk("ICRD", text("2026-09-12")), *songInfo.toTypedArray(), chunk("ICMT", text("Fixture comment")))
        val output = rebuild(info)!!

        assertEquals(info.size, output.size)
        assertEquals(listOf("INAM", "IART", "IPRD", "IGNR", "ITRK", "JUNK"), children(output).map { it.fourCc })
        assertEquals(-1, String(output, Charsets.ISO_8859_1).indexOf("2026"))
        assertEquals(-1, String(output, Charsets.ISO_8859_1).indexOf("comment"))
    }

    @Test
    fun dropsWhatFollowsAValuesEnd() {
        val info = list("INFO", chunk("INAM", "Fixture Song".toByteArray() + 0 + "Jane's draft".toByteArray()))
        val output = rebuild(info)!!
        assertEquals(-1, String(output, Charsets.ISO_8859_1).indexOf("Jane"))
        assertEquals("Fixture Song", read(output, keepsMediaInfo = true).single().detail)
    }

    @Test
    fun listsAListItCantReadAsOneBlock() {
        val damaged = chunk("LIST", ascii("INFO") + ascii("INAM") + byteArrayOf(100, 0, 0, 0))
        val items = read(damaged, keepsMediaInfo = true)
        assertEquals(listOf(MetadataItem(MetadataCategory.Other, MetadataLabel.TAGS, byteSize = 12)), items)
    }

    @Test
    fun keepsNothingFromAListWithoutSongInfo() {
        assertNull(rebuild(list("INFO", chunk("ICMT", text("Fixture comment")), chunk("INAM", text("")))))
        assertNull(rebuild(list("INFO", chunk("INAM", ByteArray(2000) { 'a'.code.toByte() }))))
    }

    @Test
    fun rewritesAShorterListWithOnlySongInfo() {
        val info = list("INFO", chunk("ICRD", text("2026-09-12")), *songInfo.toTypedArray(), chunk("ICMT", text("Fixture comment")))
        val output = rewrite(info)!!

        assertArrayEquals(list("INFO", *songInfo.toTypedArray()), output)
        assertNull(rewrite(list("INFO", chunk("ICMT", text("Fixture comment")))))
    }

    // A value stored without its zero gains one, and a list that would grow is cut instead.
    @Test
    fun neverRewritesALongerList() {
        assertNull(rewrite(list("INFO", chunk("INAM", "Song".toByteArray()))))
    }

    private fun read(info: ByteArray,
                     keepsMediaInfo: Boolean): List<MetadataItem> {
        val reader = BinaryReader(ByteArrayChannel(info))
        val riff = RiffChunkReader(reader)
        return RiffInfoList(reader, riff).read(chunkAt(reader, info), keepsMediaInfo)
    }

    private fun rebuild(info: ByteArray): ByteArray? {
        val reader = BinaryReader(ByteArrayChannel(info))
        val range = RiffInfoList(reader, RiffChunkReader(reader)).rebuild(chunkAt(reader, info)) ?: return null
        return ByteArrayOutputStream().also { range.writeTo(it) }.toByteArray()
    }

    private fun rewrite(info: ByteArray): ByteArray? {
        val reader = BinaryReader(ByteArrayChannel(info))
        return RiffInfoList(reader, RiffChunkReader(reader)).rewrite(chunkAt(reader, info))
    }

    private fun children(info: ByteArray): List<RiffChunk> {
        val reader = BinaryReader(ByteArrayChannel(info))
        return RiffChunkReader(reader).children(chunkAt(reader, info))
    }

    // A whole LIST chunk on its own, as a parent RIFF would hand it over.
    private fun chunkAt(reader: BinaryReader,
                        bytes: ByteArray): RiffChunk {
        reader.seek(4)
        reader.byteOrder = ByteOrder.LITTLE_ENDIAN
        val dataLength = reader.readU32()
        return RiffChunk(RiffChunkReader.LIST, 0, 8, dataLength, bytes.size.toLong())
    }

    // endregion Methods
}
