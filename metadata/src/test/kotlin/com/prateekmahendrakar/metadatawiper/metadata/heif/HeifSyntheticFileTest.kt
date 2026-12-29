package com.prateekmahendrakar.metadatawiper.metadata.heif

import com.prateekmahendrakar.metadatawiper.metadata.FileFormat
import com.prateekmahendrakar.metadatawiper.metadata.HandlerHarness
import com.prateekmahendrakar.metadatawiper.metadata.MalformedFileException
import com.prateekmahendrakar.metadatawiper.metadata.MetadataCategory
import com.prateekmahendrakar.metadatawiper.metadata.MetadataItem
import com.prateekmahendrakar.metadatawiper.metadata.MetadataWarning
import com.prateekmahendrakar.metadatawiper.metadata.MetadataWarningKind
import com.prateekmahendrakar.metadatawiper.metadata.StripOptions
import com.prateekmahendrakar.metadatawiper.metadata.io.BinaryReader
import com.prateekmahendrakar.metadatawiper.metadata.io.ByteArrayChannel
import com.prateekmahendrakar.metadatawiper.metadata.isobmff.Box
import com.prateekmahendrakar.metadatawiper.metadata.isobmff.BoxReader
import com.prateekmahendrakar.metadatawiper.metadata.isobmff.TestBoxes.ascii
import com.prateekmahendrakar.metadatawiper.metadata.isobmff.TestBoxes.box
import com.prateekmahendrakar.metadatawiper.metadata.isobmff.TestBoxes.cString
import com.prateekmahendrakar.metadatawiper.metadata.isobmff.TestBoxes.fullBox
import com.prateekmahendrakar.metadatawiper.metadata.isobmff.TestBoxes.u16
import com.prateekmahendrakar.metadatawiper.metadata.isobmff.TestBoxes.u32
import com.prateekmahendrakar.metadatawiper.metadata.isobmff.TestBoxes.u64
import com.prateekmahendrakar.metadatawiper.metadata.movie.MovieBuilder
import com.prateekmahendrakar.metadatawiper.metadata.movie.MovieTestTrack
import com.prateekmahendrakar.metadatawiper.metadata.tiff.ExifBlockInspector
import com.prateekmahendrakar.metadatawiper.metadata.tiff.TiffBuilder
import com.prateekmahendrakar.metadatawiper.metadata.tiff.TiffTag
import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Assert.assertThrows
import org.junit.Assert.assertTrue
import org.junit.Test
import java.nio.ByteOrder

class HeifSyntheticFileTest {

    private val harness = HandlerHarness(HeifHandler(FileFormat.Heif))

    // Larger than any metadata payload here, so a metadata extent pointed at it lies wholly inside it.
    private val image = ByteArray(256) { (it * 7).toByte() }

    private val exif = u32(6) + "Exif".toByteArray() + ByteArray(2) +
                       TiffBuilder(ByteOrder.BIG_ENDIAN).let { it.build(listOf(it.ascii(TiffTag.MAKE, "Synthetic Co"))) }

    private val moov = box("moov")

    private val xmp = "<x:xmpmeta xmlns:x='adobe:ns:meta/'><rdf:RDF><dc:creator>Jane</dc:creator></rdf:RDF></x:xmpmeta>".toByteArray()

    private fun imageItem(id: Int = 1,
                          name: String = ""): HeifTestItem = HeifTestItem(id, "hvc1", image, name)

    private fun xmpItem(id: Int,
                        extents: Int = 1): HeifTestItem {
        return HeifTestItem(id, "mime", xmp, contentType = "application/rdf+xml", extents = extents)
    }

    @Test
    fun blanksMetadataInIdatAndSplitExtents() {
        val builder = HeifBuilder(listOf(imageItem(name = "Jane's camera roll"),
                                         HeifTestItem(2, "Exif", exif, constructionMethod = 1),
                                         xmpItem(3, extents = 2)))
        builder.ilocVersion = 2
        builder.fieldSize = 8
        val input = builder.build()

        val items = harness.inspect(input).items
        harness.assertHas(items, MetadataCategory.Device, "Make", "Synthetic Co")
        harness.assertHas(items, MetadataCategory.Other, "XMP")
        harness.assertHas(items, MetadataCategory.Other, "Item names", "1")

        val output = harness.strip(input).first
        harness.assertOnlyKeptCategoriesRemain("idat", output)
        assertEquals(input.size, output.size)
        assertTrue(output.indexOf(image) >= 0)
        assertEquals(-1, output.indexOf("Jane".toByteArray()))
        assertEquals(-1, output.indexOf("Synthetic".toByteArray()))
    }

    @Test
    fun turnsUnblankableBoxesIntoFreeBoxes() {
        val builder = HeifBuilder(listOf(imageItem()))
        builder.extraMetaBoxes = listOf(box("xml ", "<doc>Jane</doc>".toByteArray()))
        // The `free` box after the removed ones isn't at the end, so nothing can be cut off.
        builder.trailingBoxes = listOf(box("mpvd", ByteArray(32) { 1 }), box("uuid", ByteArray(16) { 2 } + "Jane".toByteArray()), moov)
        val input = builder.build()

        val items = harness.inspect(input).items
        harness.assertHas(items, MetadataCategory.EmbeddedMedia, "Motion photo video")
        harness.assertHas(items, MetadataCategory.Other, "Unknown box", "uuid")
        harness.assertHas(items, MetadataCategory.Other, "XML metadata")

        val output = harness.strip(input).first
        assertEquals(input.size, output.size)
        assertEquals(-1, output.indexOf("Jane".toByteArray()))
        val topLevel = boxes(output)
        assertEquals(listOf("ftyp", "meta", "mdat", "free", "free", "moov"), topLevel.map { it.type })
        for (box in topLevel.subList(3, 5)) {
            assertTrue(output.copyOfRange(box.headerEnd.toInt(), box.end.toInt()).all { it == 0.toByte() })
        }
        assertEquals(emptyList<MetadataItem>(), harness.inspect(output).items)
    }

    @Test
    fun cutsOffRemovedBoxesAtTheEnd() {
        val builder = HeifBuilder(listOf(imageItem()))
        builder.trailingBoxes = listOf(box("free", ByteArray(8)),
                                       box("mpvd", ByteArray(4096) { 1 }),
                                       box("skip", ByteArray(4)),
                                       box("uuid", ByteArray(16) { 2 } + "Jane".toByteArray()))
        val input = builder.build()
        val mediaDataEnd = boxes(input).single { it.type == "mdat" }.end.toInt()

        val [output, report] = harness.strip(input)
        assertArrayEquals(input.copyOf(mediaDataEnd), output)
        assertEquals(listOf("ftyp", "meta", "mdat"), boxes(output).map { it.type })
        harness.assertHas(report.removed, MetadataCategory.EmbeddedMedia, "Motion photo video")
        harness.assertHas(report.removed, MetadataCategory.Other, "Unknown box", "uuid")
        assertEquals(emptyList<MetadataItem>(), harness.inspect(output).items)
        assertArrayEquals(output, harness.strip(output).first)
    }

    @Test
    fun keepsTrailingBoxesInPlaceWhenSomethingCanPointIntoThem() {
        val motionPhoto = box("mpvd", ByteArray(32) { 1 })
        // mdat holds the first image; the second points past mpvd's 40 bytes and the free box's 8-byte header.
        val imageInTail = HeifBuilder(listOf(imageItem(1), HeifTestItem(2, "hvc1", image, mediaOffset = image.size + 48L)))
        imageInTail.trailingBoxes = listOf(motionPhoto, box("free", image))
        val unlocatedImage = HeifBuilder(listOf(imageItem(1), HeifTestItem(2, "hvc1", image, mediaOffset = 1_000_000)))
        unlocatedImage.trailingBoxes = listOf(motionPhoto)
        val sequence = HeifBuilder(listOf(imageItem()))
        sequence.trailingBoxes = listOf(moov, motionPhoto)

        val imagePastTheEnd = HeifBuilder(listOf(imageItem(1), HeifTestItem(2, "hvc1", image, mediaOffset = image.size - 16L)))
        imagePastTheEnd.trailingBoxes = listOf(motionPhoto)

        val cases = mapOf("image data in tail" to imageInTail,
                          "unlocated image data" to unlocatedImage,
                          "image data past the end" to imagePastTheEnd,
                          "moov" to sequence)
        for ([name, builder] in cases) {
            val input = builder.build()
            val output = harness.strip(input).first
            assertEquals(name, input.size, output.size)
            assertTrue(name, boxes(output).any { it.type == "free" })
            assertEquals(name, -1, output.indexOf(ByteArray(32) { 1 }))
        }
    }

    @Test
    fun warnsAboutWhatItKeeps() {
        val builder = HeifBuilder(listOf(imageItem(1),
                                         imageItem(2),
                                         imageItem(3),
                                         imageItem(4),
                                         HeifTestItem(5, "abcd", ByteArray(4))))
        builder.properties = listOf(fullBox("auxC", 0, 0, cString("urn:com:apple:photo:2020:aux:hdrgainmap")),
                                    fullBox("auxC", 0, 0, cString("urn:mpeg:mpegB:cicp:systems:auxiliary:alpha")),
                                    box("zzzz", ByteArray(4)))
        builder.associations = listOf(Triple(3, 1, false), Triple(4, 2, true), Triple(1, 3, false))
        builder.references = listOf(box("thmb", u16(2), u16(1), u16(1)),
                                    box("auxl", u16(3), u16(1), u16(1)),
                                    box("auxl", u16(4), u16(1), u16(1)))
        builder.extraMetaBoxes = listOf(box("fooo", ByteArray(2)))
        builder.trailingBoxes = listOf(moov)
        val input = builder.build()

        val result = harness.inspect(input)
        assertEquals(emptyList<MetadataItem>(), result.items)
        assertEquals(listOf(MetadataWarning(MetadataWarningKind.UnknownBoxesKept, listOf("fooo")),
                            MetadataWarning(MetadataWarningKind.UnknownItemTypesKept, listOf("abcd")),
                            MetadataWarning(MetadataWarningKind.UnknownPropertiesKept, listOf("zzzz")),
                            HeifStripPlanner.THUMBNAIL_WARNING,
                            HeifStripPlanner.AUXILIARY_WARNING),
                     result.warnings)
        assertArrayEquals(input, harness.strip(input).first)
    }

    @Test
    fun cleansTheMovieInAnImageSequence() {
        val sequence = MovieBuilder(listOf(MovieTestTrack("pict", "hvc1", emptyList())))
        sequence.headerTime = 0x1234_5678
        sequence.moovExtras = listOf(box("udta", box("©mod", u16(4), u16(0), "Jane".toByteArray())))
        val builder = HeifBuilder(listOf(imageItem()))
        builder.trailingBoxes = listOf(sequence.movieBox())
        val input = builder.build()

        // The track has no decoder configuration, so its frames can't be read.
        val result = harness.inspect(input)
        assertEquals(listOf(MetadataWarning(MetadataWarningKind.VideoStreamNotChecked, listOf("HEVC"))), result.warnings)
        harness.assertHas(result.items, MetadataCategory.Device, "Model", "Jane")
        harness.assertHas(result.items, MetadataCategory.DateTime, "Track timestamps", "1")
        assertTrue(result.items.any { it.label == "Creation time" })

        val output = harness.strip(input).first
        assertEquals(input.size, output.size)
        assertEquals(-1, output.indexOf("Jane".toByteArray()))
        assertEquals(-1, output.indexOf(u32(0x1234_5678)))
        assertEquals(emptyList<MetadataItem>(), harness.inspect(output).items)
        assertArrayEquals(output, harness.strip(output).first)
    }

    @Test
    fun rejectsSequencesWithTwoMovies() {
        val builder = HeifBuilder(listOf(imageItem()))
        builder.trailingBoxes = listOf(moov, moov)
        assertThrows(MalformedFileException::class.java) { harness.inspect(builder.build()) }
    }

    @Test
    fun clearsEssentialFlagWhenRemovingIcc() {
        val builder = HeifBuilder(listOf(imageItem()))
        builder.properties = listOf(box("colr", ascii("prof"), ByteArray(32) { 3 }), box("ispe", ByteArray(12)))
        builder.associations = listOf(Triple(1, 1, true), Triple(1, 2, false))
        val input = builder.build()

        assertArrayEquals(input, harness.strip(input, StripOptions(keepColorProfile = true)).first)

        val output = harness.strip(input, StripOptions(keepColorProfile = false)).first
        val meta = meta(output)
        assertEquals(listOf("free", "ispe"), meta.properties.map { it.box.type })
        assertEquals(listOf(1 to false, 2 to false), meta.associations.map { it.propertyIndex to it.isEssential })
    }

    @Test
    fun blanksDescriptiveProperties() {
        val builder = HeifBuilder(listOf(imageItem()))
        builder.properties = listOf(fullBox("crtt", 0, 0, u64(3_000_000_000)),
                                    fullBox("udes", 0, 0, cString("en"), cString("Jane"), cString("Birthday"), cString("party")))
        builder.associations = listOf(Triple(1, 1, false), Triple(1, 2, false))
        val input = builder.build()

        val items = harness.inspect(input).items
        harness.assertHas(items, MetadataCategory.DateTime, "Creation time")
        harness.assertHas(items, MetadataCategory.Other, "Image description")

        val output = harness.strip(input).first
        harness.assertOnlyKeptCategoriesRemain("descriptive", output)
        assertEquals(-1, output.indexOf("Jane".toByteArray()))
        assertEquals(listOf("crtt", "udes"), meta(output).properties.map { it.box.type })
    }

    @Test
    fun blanksRegionAnnotationsAndOtherMimeData() {
        val regions = u32(0) + u16(64) + u16(48) + byteArrayOf(1) + u16(1) + byteArrayOf(0) + u16(10) + u16(10)
        val builder = HeifBuilder(listOf(imageItem(),
                                         HeifTestItem(2, "rgan", regions),
                                         HeifTestItem(3, "mime", "Jane".toByteArray(), contentType = "text/plain")))
        val input = builder.build()

        val items = harness.inspect(input).items
        harness.assertHas(items, MetadataCategory.People, "Region annotations")
        harness.assertHas(items, MetadataCategory.Other, "Embedded data", "text/plain")

        val output = harness.strip(input).first
        harness.assertOnlyKeptCategoriesRemain("regions", output)
        assertEquals(-1, output.indexOf("Jane".toByteArray()))
    }

    @Test
    fun reportsDamagedExif() {
        val damaged = u32(1000) + ByteArray(10) { 9 }
        val input = HeifBuilder(listOf(imageItem(), HeifTestItem(2, "Exif", damaged))).build()

        val result = harness.inspect(input)
        harness.assertHas(result.items, MetadataCategory.Other, "EXIF block")
        assertEquals(listOf(ExifBlockInspector.DAMAGED_WARNING), result.warnings)
        harness.assertOnlyKeptCategoriesRemain("damaged", harness.strip(input).first)
    }

    // Only a block in one piece is read for its tags; one too short for its header, or with a broken TIFF, gets a warning.
    @Test
    fun listsExifItCantReadAsOneBlock() {
        val cases = mapOf("split" to HeifTestItem(2, "Exif", exif, extents = 2),
                          "too short" to HeifTestItem(2, "Exif", ByteArray(2) { 9 }),
                          "broken TIFF" to HeifTestItem(2, "Exif", u32(0) + ByteArray(10) { 9 }))
        for ([name, item] in cases) {
            val input = HeifBuilder(listOf(imageItem(), item)).build()
            val result = harness.inspect(input)
            assertEquals(name, listOf("EXIF block"), result.items.map { it.label })
            val warnings = if (name == "split") emptyList() else listOf(ExifBlockInspector.DAMAGED_WARNING)
            assertEquals(name, warnings, result.warnings)
            harness.assertOnlyKeptCategoriesRemain(name, harness.strip(input).first)
        }
    }

    // Image data is only located to keep metadata from overlapping it, so an image that can't be located is copied as it is.
    @Test
    fun copiesImagesItCantLocate() {
        val cases = mapOf("external data" to HeifTestItem(2, "hvc1", image, dataReferenceIndex = 1),
                          "missing idat" to HeifTestItem(2, "hvc1", ByteArray(0), constructionMethod = 1),
                          "construction method 2" to HeifTestItem(2, "hvc1", image, constructionMethod = 2))
        for ([name, item] in cases) {
            val input = HeifBuilder(listOf(imageItem(), item)).build()
            assertEquals(name, emptyList<MetadataItem>(), harness.inspect(input).items)
            assertArrayEquals(name, input, harness.strip(input).first)
        }
    }

    @Test
    fun rejectsMetadataInAMissingIdatOrOverlappingOtherMetadata() {
        val cases = mapOf("missing 'idat'" to HeifBuilder(listOf(imageItem(), HeifTestItem(2, "Exif", ByteArray(0), constructionMethod = 1))),
                          "overlaps other metadata" to HeifBuilder(listOf(imageItem(),
                                                                          HeifTestItem(2, "Exif", exif),
                                                                          HeifTestItem(3, "Exif", exif, mediaOffset = image.size.toLong()))))
        for ([message, builder] in cases) {
            val failure = assertThrows(message, MalformedFileException::class.java) { harness.inspect(builder.build()) }
            assertTrue("$message: ${failure.message}", failure.message!!.contains(message))
        }
    }

    @Test
    fun readsLargeMediaDataBox() {
        val builder = HeifBuilder(listOf(imageItem(), HeifTestItem(2, "Exif", exif)))
        builder.largeMediaData = true
        val input = builder.build()

        harness.assertHas(harness.inspect(input).items, MetadataCategory.Device, "Make", "Synthetic Co")
        val output = harness.strip(input).first
        harness.assertOnlyKeptCategoriesRemain("large", output)
        assertEquals(input.size, output.size)
    }

    @Test
    fun rejectsMetadataItCantBlankSafely() {
        val cases = mapOf("construction method 2" to HeifTestItem(2, "Exif", exif, constructionMethod = 2),
                          "external data" to HeifTestItem(2, "Exif", exif, dataReferenceIndex = 1),
                          "outside media data" to HeifTestItem(2, "Exif", exif, mediaOffset = -100),
                          "overlapping image" to HeifTestItem(2, "Exif", exif, mediaOffset = 0))
        for ([name, item] in cases) {
            val input = HeifBuilder(listOf(imageItem(), item)).build()
            assertThrows(name, MalformedFileException::class.java) { harness.inspect(input) }
        }
    }

    @Test
    fun rejectsFilesWithoutOneMetaBox() {
        val ftyp = box("ftyp", ascii("heic"), u32(0), ascii("mif1"))
        val valid = HeifBuilder(listOf(imageItem())).build()
        val metaBox = boxes(valid).single { it.type == "meta" }
        val metaBytes = valid.copyOfRange(metaBox.start.toInt(), metaBox.end.toInt())

        val cases = mapOf("no meta" to ftyp + box("mdat", image),
                          "two metas" to valid + metaBytes,
                          "no ftyp" to box("free", ByteArray(4)) + valid)
        for ([name, input] in cases) {
            assertThrows(name, MalformedFileException::class.java) { harness.inspect(input) }
        }

        val compact = assertThrows(MalformedFileException::class.java) { harness.inspect(ftyp + box("mini", ByteArray(8))) }
        assertTrue(compact.message!!.contains("'mini'"))
    }

    // Compressed XMP can't be swapped for an empty document, so it's zeroed like other data.
    @Test
    fun removesXmlBoxesLinksAndCompressedXmp() {
        val packed = HeifTestItem(3, "mime", "Jane's packed XMP".toByteArray(), contentType = "application/rdf+xml", contentEncoding = "deflate")
        val builder = HeifBuilder(listOf(imageItem(), HeifTestItem(2, "uri ", "https://jane.example".toByteArray()), packed))
        builder.extraMetaBoxes = listOf(fullBox("xml ", 0, 0, "<jane/>".toByteArray()), fullBox("bxml", 0, 0, ByteArray(4) { 1 }))
        val input = builder.build()

        val items = harness.inspect(input).items
        assertEquals(listOf("Linked data", "XML metadata", "XML metadata", "XMP"), items.map { it.label }.sorted())
        val output = harness.strip(input).first
        harness.assertOnlyKeptCategoriesRemain("xml", output)
        assertEquals(-1, output.indexOf("Jane".toByteArray()))
        assertEquals(-1, output.indexOf("jane".toByteArray()))
    }

    // HEIF readers turn the picture by its properties, so the EXIF copy of the orientation isn't listed as removed.
    @Test
    fun doesntListTheExifOrientation() {
        val tiff = TiffBuilder(ByteOrder.BIG_ENDIAN).let { it.build(listOf(it.ascii(TiffTag.MAKE, "Synthetic Co"), it.short(TiffTag.ORIENTATION, 6))) }
        val input = HeifBuilder(listOf(imageItem(), HeifTestItem(2, "Exif", u32(6) + "Exif".toByteArray() + ByteArray(2) + tiff))).build()

        val items = harness.inspect(input).items
        harness.assertHas(items, MetadataCategory.Device, "Make", "Synthetic Co")
        assertTrue(items.none { it.category == MetadataCategory.Orientation })
    }

    // An item with no `iloc` entry has nothing to blank or keep, and an extent of length 0 runs to the end of its data.
    @Test
    fun skipsItemsWithoutALocationAndReadsAnExtentToTheEnd() {
        val input = HeifBuilder(listOf(imageItem(),
                                       HeifTestItem(2, "Exif", exif, isLocated = false),
                                       HeifTestItem(3, "hvc1", image, isLocated = false),
                                       HeifTestItem(4, "hvc1", ByteArray(0)))).build()

        assertEquals(emptyList<MetadataItem>(), harness.inspect(input).items)
        assertArrayEquals(input, harness.strip(input).first)
    }

    private fun boxes(bytes: ByteArray): List<Box> = BoxReader(BinaryReader(ByteArrayChannel(bytes))).read(0, bytes.size.toLong())

    private fun meta(bytes: ByteArray): HeifMeta {
        val reader = BinaryReader(ByteArrayChannel(bytes))
        val boxReader = BoxReader(reader)
        return HeifMetaReader(reader, boxReader).read(boxes(bytes).single { it.type == "meta" })
    }

    private fun ByteArray.indexOf(needle: ByteArray): Int {
        return (0..size - needle.size).firstOrNull { start -> needle.indices.all { this[start + it] == needle[it] } } ?: -1
    }
}
