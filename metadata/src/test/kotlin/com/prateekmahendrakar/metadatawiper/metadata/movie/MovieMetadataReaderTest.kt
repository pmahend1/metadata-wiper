package com.prateekmahendrakar.metadatawiper.metadata.movie

import com.prateekmahendrakar.metadatawiper.metadata.MetadataCategory
import com.prateekmahendrakar.metadatawiper.metadata.MetadataItem
import com.prateekmahendrakar.metadatawiper.metadata.MetadataLabel
import com.prateekmahendrakar.metadatawiper.metadata.io.BinaryReader
import com.prateekmahendrakar.metadatawiper.metadata.io.ByteArrayChannel
import com.prateekmahendrakar.metadatawiper.metadata.isobmff.BoxReader
import com.prateekmahendrakar.metadatawiper.metadata.isobmff.TestBoxes.ascii
import com.prateekmahendrakar.metadatawiper.metadata.isobmff.TestBoxes.box
import com.prateekmahendrakar.metadatawiper.metadata.isobmff.TestBoxes.fullBox
import com.prateekmahendrakar.metadatawiper.metadata.isobmff.TestBoxes.u16
import com.prateekmahendrakar.metadatawiper.metadata.isobmff.TestBoxes.u32
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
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

    private fun key(name: String) = u32(8L + name.length) + ascii("mdta") + ascii(name)

    private fun read(bytes: ByteArray): List<MetadataItem> {
        val reader = BinaryReader(ByteArrayChannel(bytes))
        val boxReader = BoxReader(reader)
        return MovieMetadataReader(reader, boxReader).read(boxReader.read(0, bytes.size.toLong()).single())
    }

    // endregion Methods
}
