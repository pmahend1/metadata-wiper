package com.prateekmahendrakar.metadatawiper.metadata.movie

import com.prateekmahendrakar.metadatawiper.metadata.MetadataCategory
import com.prateekmahendrakar.metadatawiper.metadata.MetadataItem
import com.prateekmahendrakar.metadatawiper.metadata.Iso6709
import com.prateekmahendrakar.metadatawiper.metadata.MetadataLabel
import com.prateekmahendrakar.metadatawiper.metadata.StripOptions
import com.prateekmahendrakar.metadatawiper.metadata.io.BinaryReader
import com.prateekmahendrakar.metadatawiper.metadata.io.ByteArrayChannel
import com.prateekmahendrakar.metadatawiper.metadata.jpeg.JpegTestData
import com.prateekmahendrakar.metadatawiper.metadata.isobmff.Box
import com.prateekmahendrakar.metadatawiper.metadata.isobmff.BoxReader
import com.prateekmahendrakar.metadatawiper.metadata.isobmff.TestBoxes.ascii
import com.prateekmahendrakar.metadatawiper.metadata.isobmff.TestBoxes.box
import com.prateekmahendrakar.metadatawiper.metadata.isobmff.TestBoxes.fullBox
import com.prateekmahendrakar.metadatawiper.metadata.isobmff.TestBoxes.u16
import com.prateekmahendrakar.metadatawiper.metadata.isobmff.TestBoxes.u32
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

// The rows a `udta` or `meta` box is listed as. The box is freed whatever it holds, so these only decide what the user sees.
class MovieMetadataReaderTest {

    // region Methods

    @Test
    fun namesVendorBoxesYearsAndEmptyTitles() {
        val udta = box("udta",
                       box("smta", ByteArray(4)),
                       fullBox("yrrc", 0, 0, u16(2026)),
                       fullBox("yrrc", 0, 0),
                       box("name"))
        assertEquals(listOf(MetadataItem(MetadataCategory.Device, MetadataLabel.VENDOR_DATA, "smta", 12),
                            MetadataItem(MetadataCategory.DateTime, MetadataLabel.DATE_TIME_ORIGINAL, "2026", 14),
                            MetadataItem(MetadataCategory.DateTime, MetadataLabel.DATE_TIME_ORIGINAL, "", 12),
                            MetadataItem(MetadataCategory.Other, MetadataLabel.TITLE, "", 8)),
                     read(udta))
    }

    // Padding a strip has zeroed isn't listed again, so a cleaned file reads as clean.
    @Test
    fun listsPaddingOnlyWhenItHoldsData() {
        val udta = box("udta", box("free", ByteArray(4)), box("skip", ascii("Jane")))
        assertEquals(listOf(MetadataItem(MetadataCategory.Other, MetadataLabel.LEFTOVER_DATA, byteSize = 4)), read(udta))
    }

    @Test
    fun showsALocationWithoutAPlaceNameAsBlank() {
        val udta = box("udta", fullBox("loci", 0, 0, u16(0), ascii("Home")))
        assertEquals(listOf(MetadataItem(MetadataCategory.Location, MetadataLabel.GPS, "", 18)), read(udta))
    }

    @Test
    fun readsAMetaWithDamagedKeysAsOneUnknownBox() {
        val meta = fullBox("meta", 0, 0, fullBox("keys", 0, 0, u32(1), u32(4), ascii("mdta")))
        assertEquals(listOf(MetadataItem(MetadataCategory.Other, MetadataLabel.UNKNOWN_BOX, "meta", meta.size.toLong())), read(meta))
    }

    // A key the reader doesn't know is still put under Location when its name says it's one.
    @Test
    fun namesUnknownKeysAndShortValues() {
        val keys = fullBox("keys", 0, 0, u32(2), key("com.example.location.home"), key("com.android.model"))
        val ilst = box("ilst",
                       box(String(charArrayOf(0.toChar(), 0.toChar(), 0.toChar(), 1.toChar())), ByteArray(0)),
                       box(String(charArrayOf(0.toChar(), 0.toChar(), 0.toChar(), 2.toChar())), box("data", u32(1))))
        val meta = fullBox("meta", 0, 0, keys, ilst)
        assertEquals(listOf(MetadataItem(MetadataCategory.Location, MetadataLabel.UNKNOWN_BOX, "com.example.location.home", 8),
                            MetadataItem(MetadataCategory.Device, MetadataLabel.MODEL, "", 20)),
                     read(meta))
    }

    @Test
    fun findsNoItemListWithoutAnItunesHandler() {
        val meta = fullBox("meta", 0, 0, fullBox("hdlr", 0, 0), box("ilst"))
        val bytes = BinaryReader(ByteArrayChannel(meta))
        val boxReader = BoxReader(bytes)
        assertNull(MovieMetadataReader(bytes, boxReader).itemList(boxReader.read(0, meta.size.toLong()).single()))
    }

    @Test
    fun findsNoItemListWithoutAHandlerOrAListOrWithKeys() {
        val metas = listOf(fullBox("meta", 0, 0, box("ilst")),
                           fullBox("meta", 0, 0, handler("mdir")),
                           fullBox("meta", 0, 0, handler("mdir"), fullBox("keys", 0, 0, u32(0)), box("ilst")))
        for (meta in metas) {
            val [reader, box] = readerOf(meta)
            assertNull(reader.itemList(box))
        }
    }

    @Test
    fun keepsNoTextEntryOver64KiB() {
        val [reader, entry] = readerOf(box("©nam", data(1, ByteArray(64 * 1024))))
        assertFalse(reader.isMediaInfo(entry))
    }

    // Only the JPEG is a picture; the rest of the entry's children can't be kept.
    @Test
    fun keepsOnlyTheCoverPicturesItCanRead() {
        val photo = JpegTestData.fixture("jpeg-camera.jpg")
        val covr = box("covr", data(13, photo), data(13, ascii("not a picture")), box("data", u32(13)), box("name"))
        val [reader, entry] = readerOf(covr)
        val kept = reader.keptEntry(entry, StripOptions())!!
        val keptReader = BoxReader(BinaryReader(ByteArrayChannel(kept)))
        assertEquals(listOf("data"), keptReader.readChildren(keptReader.read(0, kept.size.toLong()).single()).map { it.type })

        val listed = read(fullBox("meta", 0, 0, handler("mdir"), box("ilst", covr)), keepsMediaInfo = true)
        assertEquals(MetadataItem(MetadataCategory.MediaInfo, MetadataLabel.COVER_ART, "", covr.size.toLong()), listed.first())
        assertTrue(listed.any { it.category == MetadataCategory.Location })
    }

    @Test
    fun namesFreeformStoreAndUnknownEntries() {
        val unnamed = box("----", data(1, ascii("a")))
        val emptyName = box("----", fullBox("name", 0, 0), data(1, ascii("b")))
        val noStoreId = box("cnID", box("data", u32(21), u32(0), u32(5)))
        val storeId = box("sfID", data(1, ascii("143441")))
        val unknown = box("zzzz", data(1, ascii("c")))
        val meta = fullBox("meta", 0, 0, handler("mdir"), box("free"), box("ilst", unnamed, emptyName, noStoreId, storeId, unknown))
        assertEquals(listOf(MetadataItem(MetadataCategory.Other, MetadataLabel.TAG_FIELD, "a", unnamed.size.toLong()),
                            MetadataItem(MetadataCategory.Other, MetadataLabel.TAG_FIELD, "b", emptyName.size.toLong()),
                            MetadataItem(MetadataCategory.Other, MetadataLabel.STORE_ID, "cnID", noStoreId.size.toLong()),
                            MetadataItem(MetadataCategory.Other, MetadataLabel.STORE_ID, "143441", storeId.size.toLong()),
                            MetadataItem(MetadataCategory.Other, MetadataLabel.UNKNOWN_BOX, "zzzz", unknown.size.toLong())),
                     read(meta))
    }

    // With `keys`, an entry is named by its index, so `----` and `©xyz` are just keys that don't exist.
    @Test
    fun namesEntriesWithoutAKeyByTheirType() {
        val keys = fullBox("keys", 0, 0, u32(1), key("com.apple.quicktime.location.ISO6709"))
        val freeform = box("----", data(1, ascii("a")))
        val point = box("©xyz", data(1, ascii("+48.8584+002.2945/")))
        val meta = fullBox("meta", 0, 0, keys, box("ilst", freeform, point))
        assertEquals(listOf(MetadataItem(MetadataCategory.Other, MetadataLabel.UNKNOWN_BOX, "----", freeform.size.toLong()),
                            MetadataItem(MetadataCategory.Other, MetadataLabel.UNKNOWN_BOX, "©xyz", point.size.toLong())),
                     read(meta))
    }

    @Test
    fun keepsNothingFromAListWithoutAnItunesHandler() {
        val title = box("©nam", data(1, ascii("Song")))
        val meta = fullBox("meta", 0, 0, handler("abcd"), box("ilst", title))
        assertEquals(listOf(MetadataItem(MetadataCategory.Other, MetadataLabel.TITLE, "Song", title.size.toLong())), read(meta, keepsMediaInfo = true))
        assertEquals(emptyList<MetadataItem>(), read(fullBox("meta", 0, 0)))
    }

    @Test
    fun readsAMetaWithAKeyPastItsEndAsOneUnknownBox() {
        val meta = fullBox("meta", 0, 0, fullBox("keys", 0, 0, u32(1), u32(100), ascii("mdta")))
        assertEquals(listOf(MetadataItem(MetadataCategory.Other, MetadataLabel.UNKNOWN_BOX, "meta", meta.size.toLong())), read(meta))
    }

    @Test
    fun readsThreeGppTextLocationsAndUnknownBoxes() {
        val utf16 = fullBox("auth", 0, 0, u16(0), byteArrayOf(0xFE.toByte(), 0xFF.toByte()), "Ann".toByteArray(Charsets.UTF_16BE))
        val oneByte = fullBox("auth", 0, 0, u16(0), byteArrayOf(0x41))
        val notAMark = fullBox("auth", 0, 0, u16(0), byteArrayOf(0xFE.toByte(), 0x41))
        val location = fullBox("loci", 0, 0, u16(0), ascii("Home"), byteArrayOf(0, 0), u32(2L * 65536 + 16384), u32(48L * 65536 + 32768))
        val unknown = box("zzzz")
        val udta = box("udta", utf16, oneByte, notAMark, location, unknown)
        assertEquals(listOf(MetadataItem(MetadataCategory.People, MetadataLabel.ARTIST, "Ann", utf16.size.toLong()),
                            MetadataItem(MetadataCategory.People, MetadataLabel.ARTIST, "A", oneByte.size.toLong()),
                            MetadataItem(MetadataCategory.People, MetadataLabel.ARTIST, String(byteArrayOf(0xFE.toByte(), 0x41)), notAMark.size.toLong()),
                            MetadataItem(MetadataCategory.Location, MetadataLabel.GPS, Iso6709.format(48.5, 2.25), location.size.toLong()),
                            MetadataItem(MetadataCategory.Other, MetadataLabel.UNKNOWN_BOX, "zzzz", unknown.size.toLong())),
                     read(udta))
    }

    private fun key(name: String) = u32(8L + name.length) + ascii("mdta") + ascii(name)

    private fun handler(handlerType: String): ByteArray = fullBox("hdlr", 0, 0, u32(0), ascii(handlerType), u32(0), u32(0), u32(0), ByteArray(1))

    private fun data(type: Long,
                     payload: ByteArray): ByteArray = box("data", u32(type), u32(0), payload)

    private fun readerOf(bytes: ByteArray): Pair<MovieMetadataReader, Box> {
        val reader = BinaryReader(ByteArrayChannel(bytes))
        val boxReader = BoxReader(reader)
        return MovieMetadataReader(reader, boxReader) to boxReader.read(0, bytes.size.toLong()).single()
    }

    private fun read(bytes: ByteArray,
                     keepsMediaInfo: Boolean = false): List<MetadataItem> {
        val [reader, box] = readerOf(bytes)
        return reader.read(box, keepsMediaInfo)
    }

    // endregion Methods
}
