package com.prateekmahendrakar.metadatawiper.metadata.matroska

import com.prateekmahendrakar.metadatawiper.metadata.FileFormat
import com.prateekmahendrakar.metadatawiper.metadata.HandlerHarness
import com.prateekmahendrakar.metadatawiper.metadata.MetadataCategory
import com.prateekmahendrakar.metadatawiper.metadata.MetadataItem
import com.prateekmahendrakar.metadatawiper.metadata.MetadataLabel
import com.prateekmahendrakar.metadatawiper.metadata.StripOptions
import com.prateekmahendrakar.metadatawiper.metadata.ebml.EbmlBuilder
import com.prateekmahendrakar.metadatawiper.metadata.ebml.EbmlElement
import com.prateekmahendrakar.metadatawiper.metadata.ebml.EbmlId
import com.prateekmahendrakar.metadatawiper.metadata.ebml.EbmlReader
import com.prateekmahendrakar.metadatawiper.metadata.io.BinaryReader
import com.prateekmahendrakar.metadatawiper.metadata.io.ByteArrayChannel
import com.prateekmahendrakar.metadatawiper.metadata.jpeg.JpegHandler
import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import java.util.zip.CRC32

// "Keep song and movie info" in Matroska: the Segment title, whole-file song tags and cover attachments, all rewritten in place.
class MatroskaMediaInfoTest {

    // region State

    private val harness = HandlerHarness(MatroskaHandler(FileFormat.Matroska))
    private val removeAll = StripOptions(keepMediaInfo = false)

    private val block = EbmlBuilder.element(EbmlId.SIMPLE_BLOCK, ByteArray(32) { (it + 1).toByte() })
    private val tracks = EbmlBuilder.master(EbmlId.TRACKS,
                                            EbmlBuilder.master(EbmlId.TRACK_ENTRY,
                                                               EbmlBuilder.unsigned(0xD7L, 1),
                                                               EbmlBuilder.unsigned(0x73C5L, 77),
                                                               EbmlBuilder.unsigned(EbmlId.TRACK_TYPE, 2)))
    private val cluster = EbmlBuilder.master(EbmlId.CLUSTER, EbmlBuilder.unsigned(0xE7L, 0), block)

    private val albumTag = EbmlBuilder.master(EbmlId.TAG,
                                              EbmlBuilder.master(EbmlId.TARGETS, EbmlBuilder.unsigned(EbmlId.TARGET_TYPE_VALUE, 50)),
                                              simpleTag("TITLE", "Fixture Album"),
                                              EbmlBuilder.master(EbmlId.SIMPLE_TAG,
                                                                 EbmlBuilder.text(EbmlId.TAG_NAME, "ARTIST"),
                                                                 EbmlBuilder.text(EbmlId.TAG_STRING, "Jane Band\u0000secret leftover"),
                                                                 simpleTag("URL", "https://jane.example")),
                                              simpleTag("album", "Fixture Album"),
                                              simpleTag("GENRE", "Folk"),
                                              simpleTag("PART_NUMBER", "3"),
                                              simpleTag("DATE_RECORDED", "2026-09-12"),
                                              simpleTag("COMMENT", "Recorded at Jane's flat"),
                                              EbmlBuilder.master(EbmlId.SIMPLE_TAG,
                                                                 EbmlBuilder.text(EbmlId.TAG_NAME, "COMPOSER"),
                                                                 EbmlBuilder.element(0x4485L, "binary".toByteArray())))

    private val trackTag = EbmlBuilder.master(EbmlId.TAG,
                                              EbmlBuilder.master(EbmlId.TARGETS, EbmlBuilder.unsigned(EbmlId.TAG_TRACK_UID, 77)),
                                              simpleTag("TITLE", "Jane's track name"),
                                              simpleTag("ENCODER", "Lavc"))

    private val leftoverTags = EbmlBuilder.master(EbmlId.TAGS, EbmlBuilder.master(EbmlId.TAG, simpleTag("ARTIST", "Old Owner")))

    private val identifyingText = listOf("secret", "jane.example", "2026", "Jane's", "Lavc", "Old Owner", "binary", "Joe")

    // endregion State

    // region Methods

    @Test
    fun keepsWholeFileSongTagsAndRemovesTheRest() {
        val input = file(EbmlBuilder.master(EbmlId.TAGS, albumTag, trackTag), leftoverTags)
        val [output, report] = harness.strip(input)

        assertEquals(input.size, output.size)
        assertEquals(listOf("Title" to "Fixture Album", "Artist" to "Jane Band", "Album" to "Fixture Album", "Genre" to "Folk", "Track number" to "3"),
                     report.kept.map { it.label to it.detail })
        harness.assertHas(report.removed, MetadataCategory.People, "Composer", "")
        harness.assertHas(report.removed, MetadataCategory.Other, "Title", "Jane's track name")
        harness.assertHas(report.removed, MetadataCategory.People, "Artist", "Old Owner")
        harness.assertOnlyKeptCategoriesRemain("tags", output)
        assertEquals(report.kept.map { it.label }, harness.inspect(output).items.map { it.label })
        assertArrayEquals(output, harness.strip(output).first)

        val text = String(output, Charsets.ISO_8859_1)
        for (removed in identifyingText) {
            assertEquals("Still holds $removed", -1, text.indexOf(removed))
        }
        assertTrue(text.contains("Jane Band"))
        assertTrue(text.contains("album"))
        assertArrayEquals(cluster, output.copyOfRange(input.size - cluster.size, input.size))
    }

    @Test
    fun rebuildsTagsAsKeptTagsThenAVoid() {
        val input = file(EbmlBuilder.master(EbmlId.TAGS, albumTag, trackTag))
        val output = harness.strip(input).first

        val reader = reader(output)
        val tags = reader.children(segment(output)).first { it.id == EbmlId.TAGS }
        val children = reader.children(tags)
        assertEquals(listOf(EbmlId.TAG, EbmlId.VOID), children.map { it.id })
        val tagChildren = reader.children(children[0])
        assertEquals(EbmlId.TARGETS, tagChildren[0].id)
        assertEquals(50L, reader.readUnsigned(reader.children(tagChildren[0]).single()))
        assertEquals(5, tagChildren.count { it.id == EbmlId.SIMPLE_TAG })
        assertTrue(reader.readBytes(children[1]).all { it == 0.toByte() })
    }

    @Test
    fun voidsTagsWithNothingToKeep() {
        val input = file(EbmlBuilder.master(EbmlId.TAGS, trackTag))
        val [output, report] = harness.strip(input)

        assertEquals(emptyList<MetadataItem>(), report.kept)
        val tagsStart = indexOf(input, EbmlBuilder.id(EbmlId.TAGS))
        assertEquals(EbmlId.VOID, reader(output).readElement(tagsStart.toLong(), output.size.toLong(), 1).id)
    }

    @Test
    fun removesSongInfoWhenAskedTo() {
        val input = file(EbmlBuilder.master(EbmlId.TAGS, albumTag), title = "Fixture Movie")
        val [output, report] = harness.strip(input, removeAll)

        assertEquals(emptyList<MetadataItem>(), report.kept)
        assertTrue(report.removed.any { it.category == MetadataCategory.MediaInfo && it.label == "Title" && it.detail == "Fixture Movie" })
        assertEquals(emptyList<MetadataItem>(), harness.inspect(output).items)
        val text = String(output, Charsets.ISO_8859_1)
        assertEquals(-1, text.indexOf("Fixture"))
        assertEquals(-1, text.indexOf("Jane"))
    }

    @Test
    fun keepsTheSegmentTitleWithoutWhatFollowsItsEnd() {
        val input = file(title = "Fixture Movie\u0000Jane's draft title")
        val [output, report] = harness.strip(input)

        harness.assertHas(report.kept, MetadataCategory.MediaInfo, "Title", "Fixture Movie")
        assertTrue(String(output, Charsets.ISO_8859_1).contains("Fixture Movie"))
        assertEquals(-1, String(output, Charsets.ISO_8859_1).indexOf("Jane"))
        assertArrayEquals(output, harness.strip(output).first)
    }

    @Test
    fun keepsTheCoverWithoutItsLocation() {
        val photo = harness.fixture("jpeg-camera.jpg")
        assertTrue(JpegHandler().inspect(ByteArrayChannel(photo)).items.any { it.category == MetadataCategory.Location })
        val attachments = EbmlBuilder.masterWithCrc(EbmlId.ATTACHMENTS,
                                                    attachment("cover.jpg", "image/jpeg", photo, "Jane's cover"),
                                                    attachment("holiday.jpg", "image/jpeg", photo, ""))
        val input = file(attachments = attachments)

        val inspected = harness.inspect(input).items
        harness.assertHas(inspected, MetadataCategory.MediaInfo, MetadataLabel.COVER_ART, "cover.jpg")
        harness.assertHas(inspected, MetadataCategory.Thumbnail, MetadataLabel.THUMBNAIL, "holiday.jpg")

        val [output, report] = harness.strip(input)
        assertEquals(input.size, output.size)
        assertEquals(listOf(MetadataLabel.COVER_ART), report.kept.filter { it.category == MetadataCategory.MediaInfo }.map { it.label })
        assertTrue(report.removed.any { it.category == MetadataCategory.Location })
        harness.assertOnlyKeptCategoriesRemain("cover", output)
        assertArrayEquals(output, harness.strip(output).first)

        val reader = reader(output)
        val outputAttachments = reader.children(segment(output)).first { it.id == EbmlId.ATTACHMENTS }
        val files = reader.children(outputAttachments).filter { it.id == EbmlId.ATTACHED_FILE }
        val fields = reader.children(files.single())
        assertEquals(listOf(EbmlId.FILE_NAME, EbmlId.FILE_MEDIA_TYPE, EbmlId.FILE_DATA, EbmlId.FILE_UID, EbmlId.VOID), fields.map { it.id })
        val picture = reader.readBytes(fields.first { it.id == EbmlId.FILE_DATA })
        assertTrue(JpegHandler().inspect(ByteArrayChannel(picture)).items.none { it.category == MetadataCategory.Location })
        assertEquals(-1, indexOf(output, "holiday".toByteArray()))
        assertEquals(-1, indexOf(output, "Jane".toByteArray()))
        assertTrue(crcMatches(output, outputAttachments))
    }

    // A kept Tag keeps its target level and type; any other field of its Targets could say more than the level.
    @Test
    fun keepsOnlyTheTargetLevelOfAKeptTag() {
        val targets = EbmlBuilder.master(EbmlId.TARGETS,
                                         EbmlBuilder.unsigned(EbmlId.TARGET_TYPE_VALUE, 50),
                                         EbmlBuilder.text(EbmlId.TARGET_TYPE, "ALBUM"),
                                         EbmlBuilder.unsigned(0x63FFL, 1))
        val output = harness.strip(file(EbmlBuilder.master(EbmlId.TAGS, EbmlBuilder.master(EbmlId.TAG, targets, simpleTag("TITLE", "Fixture Album"))))).first

        val reader = reader(output)
        val tags = reader.children(segment(output)).first { it.id == EbmlId.TAGS }
        val keptTargets = reader.children(reader.children(tags).first()).first()
        assertEquals(listOf(EbmlId.TARGET_TYPE_VALUE, EbmlId.TARGET_TYPE), reader.children(keptTargets).map { it.id })
    }

    // Tags that can't be read are still removed, as one row.
    @Test
    fun removesTagsItCannotRead() {
        val input = file(EbmlBuilder.master(EbmlId.TAGS, EbmlBuilder.element(EbmlId.TAG, ByteArray(3))))
        assertEquals(listOf(MetadataLabel.TAGS), harness.inspect(input).items.map { it.label })
    }

    // Fonts stay for the subtitles, so the other attachments and unknown elements around them are voided one by one.
    @Test
    fun keepsFontsAndVoidsEverythingElseInAttachments() {
        val attachments = EbmlBuilder.master(EbmlId.ATTACHMENTS,
                                             attachment("subtitles.ttf", "font/ttf", ByteArray(16) { 1 }, ""),
                                             attachment("notes.pdf", "application/pdf", "Jane's notes".toByteArray(), ""),
                                             EbmlBuilder.text(0x4FFFL, "unknown"))
        val [output, report] = harness.strip(file(attachments = attachments))

        harness.assertHas(report.removed, MetadataCategory.EmbeddedMedia, MetadataLabel.ATTACHED_FILE, "notes.pdf")
        harness.assertHas(report.removed, MetadataCategory.Other, MetadataLabel.UNKNOWN_ELEMENT, "0x4FFF")
        assertEquals(-1, indexOf(output, "Jane".toByteArray()))
        assertEquals(-1, indexOf(output, "unknown".toByteArray()))
    }

    @Test
    fun removesCoversItCannotKeep() {
        val photo = harness.fixture("jpeg-camera.jpg")
        val attachments = EbmlBuilder.master(EbmlId.ATTACHMENTS,
                                             attachment("cover.png", "image/png", "not a picture".toByteArray(), ""),
                                             attachment("Jane cover.jpg", "image/jpeg", photo, ""))
        val [output, report] = harness.strip(file(attachments = attachments))

        assertEquals(emptyList<MetadataItem>(), report.kept)
        assertTrue(report.removed.all { it.category == MetadataCategory.Thumbnail })
        assertEquals(-1, indexOf(output, "cover".toByteArray()))
    }

    @Test
    fun removesTheCoverWhenAskedTo() {
        val attachments = EbmlBuilder.master(EbmlId.ATTACHMENTS, attachment("cover.jpg", "image/jpeg", harness.fixture("jpeg-camera.jpg"), ""))
        val input = file(attachments = attachments)
        val [output, report] = harness.strip(input, removeAll)

        assertTrue(report.removed.any { it.category == MetadataCategory.MediaInfo && it.label == MetadataLabel.COVER_ART })
        assertEquals(emptyList<MetadataItem>(), harness.inspect(output).items)
        val attachmentsStart = indexOf(input, EbmlBuilder.id(EbmlId.ATTACHMENTS))
        assertEquals(EbmlId.VOID, reader(output).readElement(attachmentsStart.toLong(), output.size.toLong(), 1).id)
    }

    @Test
    fun removesCoversMissingWhatItKeeps() {
        val photo = harness.fixture("jpeg-clean.jpg")
        val cases = mapOf("no name" to attachedFile(EbmlBuilder.text(EbmlId.FILE_MEDIA_TYPE, "image/jpeg"), EbmlBuilder.element(EbmlId.FILE_DATA, photo)),
                          "no type" to attachedFile(EbmlBuilder.text(EbmlId.FILE_NAME, "cover.jpg"), EbmlBuilder.element(EbmlId.FILE_DATA, photo)),
                          "no data" to attachedFile(EbmlBuilder.text(EbmlId.FILE_NAME, "cover.jpg"), EbmlBuilder.text(EbmlId.FILE_MEDIA_TYPE, "image/jpeg")),
                          "other type" to attachment("cover.jpg", "image/gif", photo, ""),
                          // A UID of no bytes is rewritten as one, which leaves the rewrite a byte too long to fit.
                          "doesn't fit" to attachedFile(EbmlBuilder.text(EbmlId.FILE_NAME, "cover.jpg"),
                                                        EbmlBuilder.text(EbmlId.FILE_MEDIA_TYPE, "image/jpeg"),
                                                        EbmlBuilder.element(EbmlId.FILE_DATA, photo),
                                                        EbmlBuilder.element(EbmlId.FILE_UID, ByteArray(0))))
        for ([name, file] in cases) {
            val report = harness.strip(file(attachments = EbmlBuilder.master(EbmlId.ATTACHMENTS, file))).second

            assertEquals(name, emptyList<MetadataItem>(), report.kept)
            assertTrue(name, report.removed.isEmpty() == false)
        }
    }

    @Test
    fun keepsACoverWithoutAUidTooLongToRead() {
        val cover = attachedFile(EbmlBuilder.text(EbmlId.FILE_NAME, "cover.jpg"),
                                 EbmlBuilder.text(EbmlId.FILE_MEDIA_TYPE, "image/jpeg"),
                                 EbmlBuilder.element(EbmlId.FILE_DATA, harness.fixture("jpeg-camera.jpg")),
                                 EbmlBuilder.element(EbmlId.FILE_UID, ByteArray(9) { 1 }))
        val output = harness.strip(file(attachments = EbmlBuilder.master(EbmlId.ATTACHMENTS, cover))).first

        val reader = reader(output)
        val outputAttachments = reader.children(segment(output)).first { it.id == EbmlId.ATTACHMENTS }
        val fields = reader.children(reader.children(outputAttachments).single())
        assertEquals(listOf(EbmlId.FILE_NAME, EbmlId.FILE_MEDIA_TYPE, EbmlId.FILE_DATA, EbmlId.VOID), fields.map { it.id })
    }

    @Test
    fun zeroesFontNamesAndListsAttachmentsWithoutANameOrType() {
        val font = attachedFile(EbmlBuilder.text(EbmlId.FILE_NAME, "Jane.ttf"),
                                EbmlBuilder.text(EbmlId.FILE_MEDIA_TYPE, "font/ttf"),
                                EbmlBuilder.text(EbmlId.FILE_DESCRIPTION, "Jane's font"),
                                EbmlBuilder.element(EbmlId.VOID, ByteArray(2)),
                                EbmlBuilder.element(EbmlId.FILE_DATA, ByteArray(16) { 1 }))
        val attachments = EbmlBuilder.master(EbmlId.ATTACHMENTS,
                                             font,
                                             attachedFile(EbmlBuilder.text(EbmlId.FILE_MEDIA_TYPE, "application/pdf")),
                                             attachedFile(EbmlBuilder.text(EbmlId.FILE_NAME, "notes")))
        val [output, report] = harness.strip(file(attachments = attachments))

        harness.assertHas(report.removed, MetadataCategory.Other, MetadataLabel.FILE_NAME, "Jane.ttf")
        harness.assertHas(report.removed, MetadataCategory.Other, MetadataLabel.IMAGE_DESCRIPTION_PROPERTY, "Jane's font")
        harness.assertHas(report.removed, MetadataCategory.EmbeddedMedia, MetadataLabel.ATTACHED_FILE, "")
        harness.assertHas(report.removed, MetadataCategory.EmbeddedMedia, MetadataLabel.ATTACHED_FILE, "notes")
        assertEquals(-1, indexOf(output, "Jane".toByteArray()))
        assertEquals(-1, indexOf(output, "notes".toByteArray()))
    }

    @Test
    fun readsSimpleTagsWithMissingOrOddFields() {
        val title = EbmlBuilder.master(EbmlId.SIMPLE_TAG,
                                       EbmlBuilder.text(EbmlId.TAG_NAME, "TITLE"),
                                       EbmlBuilder.text(EbmlId.TAG_LANGUAGE, "eng"),
                                       EbmlBuilder.text(EbmlId.TAG_LANGUAGE_BCP47, "en"),
                                       EbmlBuilder.text(EbmlId.TAG_STRING, "Fixture Album"),
                                       EbmlBuilder.unsigned(0x4484L, 1))
        val wholeFile = EbmlBuilder.master(EbmlId.TAG,
                                           title,
                                           EbmlBuilder.master(EbmlId.SIMPLE_TAG, EbmlBuilder.text(EbmlId.TAG_STRING, "nameless")),
                                           EbmlBuilder.master(EbmlId.SIMPLE_TAG, EbmlBuilder.text(EbmlId.TAG_NAME, "DIRECTOR")),
                                           simpleTag("LOCATION", "Jane's street"),
                                           simpleTag("ARTIST", "J".repeat(4097)),
                                           simpleTag("G".repeat(4097), "Folk"))
        // Targets whose level and type are too long to be what they say are kept empty.
        val targets = EbmlBuilder.master(EbmlId.TARGETS,
                                         EbmlBuilder.element(EbmlId.TARGET_TYPE_VALUE, ByteArray(9)),
                                         EbmlBuilder.text(EbmlId.TARGET_TYPE, "A".repeat(4097)))
        val album = EbmlBuilder.master(EbmlId.TAG, targets, simpleTag("ALBUM", "Fixture Album"))
        val [output, report] = harness.strip(file(EbmlBuilder.master(EbmlId.TAGS, wholeFile, album)))

        assertEquals(listOf("Title" to "Fixture Album", "Album" to "Fixture Album"), report.kept.map { it.label to it.detail })
        harness.assertHas(report.removed, MetadataCategory.Other, MetadataLabel.TAGS, "nameless")
        harness.assertHas(report.removed, MetadataCategory.People, "DIRECTOR", "")
        harness.assertHas(report.removed, MetadataCategory.Location, MetadataLabel.GPS, "Jane's street")
        assertTrue(report.removed.any { it.category == MetadataCategory.People && it.label == MetadataLabel.ARTIST })

        val reader = reader(output)
        val tags = reader.children(segment(output)).first { it.id == EbmlId.TAGS }
        val [keptWholeFile, keptAlbum] = reader.children(tags)
        val keptTitle = reader.children(keptWholeFile)[1]
        assertEquals(listOf(EbmlId.TAG_NAME, EbmlId.TAG_LANGUAGE, EbmlId.TAG_LANGUAGE_BCP47, EbmlId.TAG_STRING), reader.children(keptTitle).map { it.id })
        assertEquals(emptyList<EbmlElement>(), reader.children(reader.children(keptAlbum).first()))
        for (removed in listOf("Jane", "JJJJ", "GGGG", "AAAA", "nameless", "DIRECTOR")) {
            assertEquals("Still holds $removed", -1, indexOf(output, removed.toByteArray()))
        }
    }

    private fun attachedFile(vararg fields: ByteArray): ByteArray = EbmlBuilder.master(EbmlId.ATTACHED_FILE, *fields)

    private fun file(vararg tags: ByteArray,
                     title: String? = null,
                     attachments: ByteArray = ByteArray(0)): ByteArray {
        val info = EbmlBuilder.master(EbmlId.INFO,
                                      EbmlBuilder.unsigned(EbmlId.TIMESTAMP_SCALE, 1_000_000),
                                      title?.let { EbmlBuilder.text(EbmlId.TITLE, it) } ?: ByteArray(0))
        val children = listOf(info, tracks, attachments) + tags + cluster
        return EbmlBuilder.header("matroska") + EbmlBuilder.master(EbmlId.SEGMENT, *children.toTypedArray())
    }

    private fun simpleTag(name: String,
                          value: String): ByteArray {
        return EbmlBuilder.master(EbmlId.SIMPLE_TAG, EbmlBuilder.text(EbmlId.TAG_NAME, name), EbmlBuilder.text(EbmlId.TAG_STRING, value))
    }

    private fun attachment(name: String,
                           mediaType: String,
                           data: ByteArray,
                           description: String): ByteArray {
        return EbmlBuilder.master(EbmlId.ATTACHED_FILE,
                                  if (description.isEmpty()) ByteArray(0) else EbmlBuilder.text(EbmlId.FILE_DESCRIPTION, description),
                                  EbmlBuilder.text(EbmlId.FILE_NAME, name),
                                  EbmlBuilder.text(EbmlId.FILE_MEDIA_TYPE, mediaType),
                                  EbmlBuilder.element(EbmlId.FILE_DATA, data),
                                  EbmlBuilder.unsigned(EbmlId.FILE_UID, 0x1234))
    }

    private fun crcMatches(bytes: ByteArray,
                           owner: EbmlElement): Boolean {
        val crc = reader(bytes).children(owner).first()
        val value = CRC32().apply { update(bytes, crc.end.toInt(), (owner.end - crc.end).toInt()) }.value
        return crc.id == EbmlId.CRC32 && reader(bytes).readBytes(crc).contentEquals(ByteArray(4) { (value shr (8 * it)).toByte() })
    }

    private fun segment(bytes: ByteArray): EbmlElement {
        val reader = reader(bytes)
        return reader.readElement(reader.readElement(0, bytes.size.toLong(), 0).end, bytes.size.toLong(), 0)
    }

    private fun reader(bytes: ByteArray): EbmlReader = EbmlReader(BinaryReader(ByteArrayChannel(bytes)))

    private fun indexOf(bytes: ByteArray,
                        target: ByteArray): Int {
        return (0..bytes.size - target.size).firstOrNull { start -> target.indices.all { bytes[start + it] == target[it] } } ?: -1
    }

    // endregion Methods
}
