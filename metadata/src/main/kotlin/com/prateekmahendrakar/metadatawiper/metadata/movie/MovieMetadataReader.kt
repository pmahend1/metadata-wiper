package com.prateekmahendrakar.metadatawiper.metadata.movie

import com.prateekmahendrakar.metadatawiper.metadata.Iso6709
import com.prateekmahendrakar.metadatawiper.metadata.MalformedFileException
import com.prateekmahendrakar.metadatawiper.metadata.MetadataCategory
import com.prateekmahendrakar.metadatawiper.metadata.MetadataItem
import com.prateekmahendrakar.metadatawiper.metadata.MetadataLabel
import com.prateekmahendrakar.metadatawiper.metadata.StripOptions
import com.prateekmahendrakar.metadatawiper.metadata.cover.CoverArt
import com.prateekmahendrakar.metadatawiper.metadata.io.BinaryReader
import com.prateekmahendrakar.metadatawiper.metadata.io.BlankedRange
import com.prateekmahendrakar.metadatawiper.metadata.io.FileSpan
import com.prateekmahendrakar.metadatawiper.metadata.isobmff.Box
import com.prateekmahendrakar.metadatawiper.metadata.isobmff.BoxReader
import java.nio.ByteBuffer

/*
 * Lists what a `udta` or `meta` box holds. It only decides what the user is shown: the box is
 * freed whatever it contains, so a child that can't be parsed reports the whole box as unknown
 * instead of failing the file. The one exception is the song info in the movie's own iTunes
 * item list, which MediaInfoUserData can keep: those entries are reported as MediaInfo.
 */
class MovieMetadataReader(private val reader: BinaryReader,
                          private val boxReader: BoxReader) {

    // region State

    private val device = MetadataCategory.Device
    private val dates = MetadataCategory.DateTime
    private val people = MetadataCategory.People
    private val software = MetadataCategory.Software
    private val other = MetadataCategory.Other

    // QuickTime's international text: a length, a language, then the string.
    private val quickTimeTags = mapOf("©mak" to (device to MetadataLabel.MAKE),
                                      "©mod" to (device to MetadataLabel.MODEL),
                                      "©day" to (dates to MetadataLabel.DATE_TIME_ORIGINAL),
                                      "©swr" to (software to MetadataLabel.SOFTWARE),
                                      "©too" to (software to MetadataLabel.SOFTWARE),
                                      "©nam" to (other to MetadataLabel.TITLE),
                                      "©ART" to (people to MetadataLabel.ARTIST),
                                      "©aut" to (people to MetadataLabel.ARTIST),
                                      "©cmt" to (other to MetadataLabel.COMMENT),
                                      "©des" to (other to MetadataLabel.IMAGE_DESCRIPTION),
                                      "©cpy" to (people to MetadataLabel.COPYRIGHT))

    // 3GPP's strings: version and flags, a language, then the string.
    private val threeGppTags = mapOf("auth" to (people to MetadataLabel.ARTIST),
                                     "perf" to (people to MetadataLabel.ARTIST),
                                     "titl" to (other to MetadataLabel.TITLE),
                                     "dscp" to (other to MetadataLabel.IMAGE_DESCRIPTION),
                                     "cprt" to (people to MetadataLabel.COPYRIGHT))

    private val vendorBoxes = setOf("smta", "GPMF", "FIRM", "CAME", "LENS", "PANA")

    private val itemListTags = quickTimeTags + mapOf("aART" to (people to MetadataLabel.ALBUM_ARTIST),
                                                     "©alb" to (other to MetadataLabel.ALBUM),
                                                     "©wrt" to (people to MetadataLabel.COMPOSER),
                                                     "©grp" to (other to MetadataLabel.GROUPING),
                                                     "©gen" to (other to MetadataLabel.GENRE),
                                                     "gnre" to (other to MetadataLabel.GENRE),
                                                     "trkn" to (other to MetadataLabel.TRACK_NUMBER),
                                                     "disk" to (other to MetadataLabel.DISC_NUMBER),
                                                     "©lyr" to (other to MetadataLabel.LYRICS),
                                                     "©enc" to (people to MetadataLabel.ENCODED_BY),
                                                     "cprt" to (people to MetadataLabel.COPYRIGHT),
                                                     "desc" to (other to MetadataLabel.IMAGE_DESCRIPTION),
                                                     "ldes" to (other to MetadataLabel.IMAGE_DESCRIPTION),
                                                     "apID" to (people to MetadataLabel.PURCHASER_ACCOUNT),
                                                     "ownr" to (people to MetadataLabel.OWNER),
                                                     "purd" to (dates to MetadataLabel.PURCHASE_DATE),
                                                     "sfID" to (other to MetadataLabel.STORE_ID),
                                                     "cnID" to (other to MetadataLabel.STORE_ID),
                                                     "atID" to (other to MetadataLabel.STORE_ID),
                                                     "plID" to (other to MetadataLabel.STORE_ID),
                                                     "geID" to (other to MetadataLabel.STORE_ID),
                                                     "cmID" to (other to MetadataLabel.STORE_ID),
                                                     "xid " to (other to MetadataLabel.STORE_ID),
                                                     "covr" to (MetadataCategory.Thumbnail to MetadataLabel.COVER_ART))

    // What a song or movie is, as opposed to who bought, owned or made the file.
    private val mediaInfoTags = setOf("©nam", "©ART", "aART", "©alb", "©wrt", "©gen", "gnre", "trkn", "disk", COVR)

    private val keyTags = mapOf(LOCATION_KEY to (MetadataCategory.Location to MetadataLabel.GPS),
                                "com.apple.quicktime.make" to (device to MetadataLabel.MAKE),
                                "com.apple.quicktime.model" to (device to MetadataLabel.MODEL),
                                "com.apple.quicktime.software" to (software to MetadataLabel.SOFTWARE),
                                "com.apple.quicktime.creationdate" to (dates to MetadataLabel.DATE_TIME_ORIGINAL),
                                "com.apple.quicktime.content.identifier" to (other to MetadataLabel.IMAGE_UNIQUE_ID),
                                "com.apple.quicktime.author" to (people to MetadataLabel.ARTIST),
                                "com.apple.quicktime.title" to (other to MetadataLabel.TITLE),
                                "com.apple.quicktime.description" to (other to MetadataLabel.IMAGE_DESCRIPTION),
                                "com.apple.quicktime.comment" to (other to MetadataLabel.COMMENT),
                                "com.apple.quicktime.copyright" to (people to MetadataLabel.COPYRIGHT),
                                "com.android.manufacturer" to (device to MetadataLabel.MAKE),
                                "com.android.model" to (device to MetadataLabel.MODEL),
                                "com.android.version" to (software to MetadataLabel.SOFTWARE))

    private val xmpUuid = byteArrayOf(0xBE.toByte(), 0x7A, 0xCF.toByte(), 0xCB.toByte(), 0x97.toByte(), 0xA9.toByte(),
                                      0x42, 0xE8.toByte(), 0x9C.toByte(), 0x71, 0x99.toByte(), 0x94.toByte(),
                                      0x91.toByte(), 0xE3.toByte(), 0xAF.toByte(), 0xAC.toByte())

    private companion object {
        const val UDTA = "udta"
        const val META = "meta"
        const val HDLR = "hdlr"
        const val KEYS = "keys"
        const val ILST = "ilst"
        const val ILOC = "iloc"
        const val FREE = "free"
        const val DATA = "data"
        const val GPS_POINT = "©xyz"
        const val GOOGLE_DATE = "date"
        const val SKIP = "skip"
        const val COVR = "covr"
        const val FREEFORM = "----"
        const val ITUNES_HANDLER = "mdir"
        const val NAME = "name"
        const val LOCATION = "loci"
        const val YEAR = "yrrc"
        const val LOCATION_KEY = "com.apple.quicktime.location.ISO6709"

        const val MAX_TEXT_SIZE = 4096L
        const val LANGUAGE_SIZE = 2L
        const val QUICKTIME_TEXT_HEADER_SIZE = 4L
        const val UDTA_TERMINATOR_SIZE = 4L
        const val FULL_BOX_HEADER_SIZE = 4L
        const val KEY_NAMESPACE_SIZE = 4
        const val KEY_HEADER_SIZE = 8L
        const val DATA_HEADER_SIZE = 8L
        const val DATA_TYPE_UTF8 = 1L
        const val COORDINATES_SIZE = 8
        const val FIXED_POINT_ONE = 65536.0
        const val ROLE_SIZE = 1
        const val HANDLER_TYPE_OFFSET = 4L
        const val COVER_DATA_HEADER_SIZE = 8L
        const val MAX_KEPT_TEXT_ENTRY_SIZE = 64L * 1024
        const val MAX_COVER_ENTRY_SIZE = CoverArt.MAX_SIZE + 64L * 1024
    }

    // endregion State

    // region Methods

    // [keepsMediaInfo] when the box's song info can be kept, which only MediaInfoUserData decides.
    fun read(box: Box,
             keepsMediaInfo: Boolean = false): List<MetadataItem> {
        return try {
            if (box.type == UDTA) readUserData(box, keepsMediaInfo) else readMeta(box, keepsMediaInfo)
        } catch (_: MalformedFileException) {
            listOf(unknown(box, box.type))
        }
    }

    // The iTunes item list in a `meta`, or null when it isn't one: song info is only kept from a plain iTunes list.
    fun itemList(meta: Box): ItemList? {
        val children = boxReader.read(metaChildrenStart(meta), meta.end)
        val handler = children.firstOrNull { it.type == HDLR } ?: return null
        val list = children.firstOrNull { it.type == ILST } ?: return null
        if (children.any { it.type == KEYS } || handlerType(handler) != ITUNES_HANDLER) {
            return null
        }
        return ItemList(metaChildrenStart(meta), handler, list)
    }

    fun isMediaInfo(entry: Box): Boolean {
        if (entry.type !in mediaInfoTags) {
            return false
        }
        if (entry.type == COVR) {
            return entry.end - entry.start <= MAX_COVER_ENTRY_SIZE && coverImages(entry).any { CoverArt.inspect(it.second) != null }
        }
        return entry.end - entry.start <= MAX_KEPT_TEXT_ENTRY_SIZE
    }

    // The entry as it's kept: copied, or for cover art, rebuilt from its pictures cleaned. Null when nothing of it can be kept.
    fun keptEntry(entry: Box,
                  options: StripOptions): ByteArray? {
        if (isMediaInfo(entry) == false) {
            return null
        }
        if (entry.type != COVR) {
            return bytes(entry.start, entry.end, entry.end - entry.start)
        }
        val pictures = coverImages(entry).mapNotNull { (header, image) ->
            CoverArt.clean(image, options)?.let { box(DATA, header + it) }
        }
        if (pictures.isEmpty()) {
            return null
        }
        return box(COVR, pictures.fold(ByteArray(0)) { all, picture -> all + picture })
    }

    // Each `data` child's type and locale fields, then its picture.
    private fun coverImages(covr: Box): List<Pair<ByteArray, ByteArray>> {
        return boxReader.readChildren(covr).filter { it.type == DATA && it.end - it.dataStart >= COVER_DATA_HEADER_SIZE }
                                           .map { data ->
                                               val header = bytes(data.dataStart, data.dataStart + COVER_DATA_HEADER_SIZE, COVER_DATA_HEADER_SIZE)
                                               header to bytes(data.dataStart + COVER_DATA_HEADER_SIZE, data.end, MAX_COVER_ENTRY_SIZE)
                                           }
    }

    private fun handlerType(hdlr: Box): String {
        val start = boxReader.fullBoxDataStart(hdlr) + HANDLER_TYPE_OFFSET
        if (hdlr.end - start < 4) {
            return ""
        }
        reader.seek(start)
        return reader.readAscii(4)
    }

    private fun box(type: String,
                    payload: ByteArray): ByteArray {
        val size = ByteBuffer.allocate(4).putInt(8 + payload.size).array()
        return size + type.toByteArray(Charsets.ISO_8859_1) + payload
    }

    fun isXmp(uuid: Box): Boolean {
        reader.seek(uuid.headerEnd)
        return reader.readBytes(xmpUuid.size).contentEquals(xmpUuid)
    }

    // A `meta` that can't be read might hold anything, so it counts as pointing into the media data.
    fun hasItemLocations(meta: Box): Boolean {
        return try {
            boxReader.read(metaChildrenStart(meta), meta.end).any { it.type == ILOC }
        } catch (_: MalformedFileException) {
            true
        }
    }

    // QuickTime allows a 32-bit zero after the last child, which isn't a box.
    fun userDataChildren(udta: Box): List<Box> {
        return try {
            boxReader.readChildren(udta)
        } catch (_: MalformedFileException) {
            boxReader.read(udta.dataStart, udta.end - UDTA_TERMINATOR_SIZE)
        }
    }

    // Only the first `meta` is one MediaInfoUserData keeps from.
    private fun readUserData(udta: Box,
                             keepsMediaInfo: Boolean): List<MetadataItem> {
        val children = userDataChildren(udta)
        val firstMeta = children.firstOrNull { it.type == META }
        return children.flatMap { child ->
            val type = child.type
            when {
                type == META -> readMeta(child, keepsMediaInfo && child == firstMeta)
                type == FREE || type == SKIP -> padding(child)
                type == GPS_POINT -> listOf(gps(child, Iso6709.coordinates(quickTimeText(child))))
                type == LOCATION -> listOf(gps(child, locationCoordinates(child)))
                type == GOOGLE_DATE -> listOf(item(child, dates to MetadataLabel.DATE_TIME_ORIGINAL, text(child.dataStart, child.end)))
                type == YEAR -> listOf(item(child, dates to MetadataLabel.DATE_TIME_ORIGINAL, year(child)))
                type == NAME -> listOf(item(child, other to MetadataLabel.TITLE, text(child.dataStart, child.end)))
                type in quickTimeTags -> listOf(item(child, quickTimeTags.getValue(type), quickTimeText(child)))
                type in threeGppTags -> listOf(item(child, threeGppTags.getValue(type), threeGppText(child)))
                type in vendorBoxes -> listOf(item(child, device to MetadataLabel.VENDOR_DATA, type))
                else -> listOf(unknown(child, type))
            }
        }
    }

    private fun readMeta(meta: Box,
                         keepsMediaInfo: Boolean): List<MetadataItem> {
        val children = boxReader.read(metaChildrenStart(meta), meta.end)
        val keys = children.firstOrNull { it.type == KEYS }?.let { readKeys(it) } ?: emptyList()
        val keptList = if (keepsMediaInfo) itemList(meta)?.list else null
        return children.flatMap { child ->
            when (child.type) {
                HDLR, KEYS, FREE -> emptyList()
                ILST -> boxReader.readChildren(child).flatMap { readListItem(it, keys, keepsMediaInfo = child == keptList) }
                else -> listOf(unknown(child, child.type))
            }
        }
    }

    // A padding box an editor left its old contents in is reported; one that's all zeros, as a strip leaves it, isn't.
    private fun padding(box: Box): List<MetadataItem> {
        val range = BlankedRange(FileSpan(box.headerEnd, box.end))
        if (range.isAlreadyBlank(reader)) {
            return emptyList()
        }
        return listOf(MetadataItem(other, MetadataLabel.LEFTOVER_DATA, byteSize = range.span.length))
    }

    // ISO's `meta` is a full box and QuickTime's isn't, so its first child's type tells them apart.
    private fun metaChildrenStart(meta: Box): Long {
        if (meta.end - meta.dataStart >= KEY_HEADER_SIZE) {
            reader.seek(meta.dataStart + FULL_BOX_HEADER_SIZE)
            if (reader.readAscii(HDLR.length) == HDLR) {
                return meta.dataStart
            }
        }
        return boxReader.fullBoxDataStart(meta)
    }

    private fun readKeys(keysBox: Box): List<String> {
        val keys = mutableListOf<String>()
        var position = boxReader.fullBoxDataStart(keysBox) + FULL_BOX_HEADER_SIZE
        while (keysBox.end - position >= KEY_HEADER_SIZE) {
            reader.seek(position)
            val size = reader.readU32()
            if (size < KEY_HEADER_SIZE || size > keysBox.end - position) {
                throw MalformedFileException("Metadata key at offset $position has size $size")
            }
            reader.skip(KEY_NAMESPACE_SIZE.toLong())
            keys += text(reader.position, position + size)
            position += size
        }
        return keys
    }

    // Children of `ilst` are named by a tag, or with `keys`, by a 1-based index stored in the type field.
    // A kept cover is listed with what its pictures hold themselves, which the strip cleans out of them.
    private fun readListItem(entry: Box,
                             keys: List<String>,
                             keepsMediaInfo: Boolean): List<MetadataItem> {
        val key = if (keys.isEmpty()) null else keys.getOrNull(keyIndex(entry) - 1)
        val tag = if (keys.isEmpty()) itemListTags[entry.type] else keyTags[key]
        val isKept = keepsMediaInfo && isMediaInfo(entry)
        if (isKept && entry.type == COVR) {
            val contents = coverImages(entry).flatMap { CoverArt.inspect(it.second).orEmpty() }
            return listOf(item(entry, MetadataCategory.MediaInfo to MetadataLabel.COVER_ART, "")) + contents
        }
        val value = dataValue(entry)
        return listOf(when {
            entry.type == FREEFORM && keys.isEmpty() -> MetadataItem(other, freeformName(entry) ?: MetadataLabel.TAG_FIELD, value, entry.end - entry.start)
            entry.type == GPS_POINT && keys.isEmpty() -> gps(entry, Iso6709.coordinates(value))
            tag == null -> unknownEntry(entry, key ?: entry.type)
            key == LOCATION_KEY -> gps(entry, Iso6709.coordinates(value))
            isKept -> item(entry, MetadataCategory.MediaInfo to tag.second, value)
            tag.second == MetadataLabel.STORE_ID -> item(entry, tag, value.ifEmpty { entry.type })
            else -> item(entry, tag, value)
        })
    }

    // A `----` entry names itself in a `name` child: iTunNORM, iTunSMPB, a MusicBrainz ID.
    private fun freeformName(entry: Box): String? {
        val name = boxReader.readChildren(entry).firstOrNull { it.type == NAME } ?: return null
        return text(boxReader.fullBoxDataStart(name), name.end).ifEmpty { null }
    }

    private fun keyIndex(entry: Box): Int = entry.type.fold(0) { index, char -> (index shl 8) or char.code }

    private fun unknownEntry(entry: Box,
                             name: String): MetadataItem {
        val category = if (name.contains("location")) MetadataCategory.Location else other
        return MetadataItem(category, MetadataLabel.UNKNOWN_BOX, name, entry.end - entry.start)
    }

    private fun dataValue(entry: Box): String {
        val data = boxReader.readChildren(entry).firstOrNull { it.type == DATA } ?: return ""
        if (data.end - data.dataStart < DATA_HEADER_SIZE) {
            return ""
        }
        reader.seek(data.dataStart)
        if (reader.readU32() != DATA_TYPE_UTF8) {
            return ""
        }
        return text(data.dataStart + DATA_HEADER_SIZE, data.end)
    }

    private fun quickTimeText(box: Box): String = text(box.dataStart + QUICKTIME_TEXT_HEADER_SIZE, box.end)

    private fun threeGppText(box: Box): String {
        val bytes = bytes(boxReader.fullBoxDataStart(box) + LANGUAGE_SIZE, box.end)
        val isUtf16 = bytes.size >= 2 && bytes[0] == 0xFE.toByte() && bytes[1] == 0xFF.toByte()
        val value = if (isUtf16) String(bytes, 2, bytes.size - 2, Charsets.UTF_16BE) else String(bytes, Charsets.UTF_8)
        return value.trimEnd('\u0000')
    }

    private fun year(yrrc: Box): String {
        val start = boxReader.fullBoxDataStart(yrrc)
        if (yrrc.end - start < LANGUAGE_SIZE) {
            return ""
        }
        reader.seek(start)
        return reader.readU16().toString()
    }

    // `loci` holds a name, a role byte, then longitude and latitude as signed 16.16 fixed point.
    private fun locationCoordinates(loci: Box): String {
        val bytes = bytes(boxReader.fullBoxDataStart(loci) + LANGUAGE_SIZE, loci.end)
        val nameEnd = bytes.indexOf(0)
        val start = nameEnd + 1 + ROLE_SIZE
        if (nameEnd < 0 || bytes.size - start < COORDINATES_SIZE) {
            return ""
        }
        val values = ByteBuffer.wrap(bytes, start, COORDINATES_SIZE)
        val longitude = values.int / FIXED_POINT_ONE
        val latitude = values.int / FIXED_POINT_ONE
        return Iso6709.format(latitude, longitude)
    }

    private fun text(start: Long,
                     end: Long): String = String(bytes(start, end), Charsets.UTF_8).trimEnd('\u0000')

    // A value is shown in one row of a list, so a crafted megabyte of text doesn't need reading.
    private fun bytes(start: Long,
                      end: Long,
                      limit: Long = MAX_TEXT_SIZE): ByteArray {
        if (end <= start) {
            return ByteArray(0)
        }
        reader.seek(start)
        return reader.readBytes(minOf(end - start, limit).toInt())
    }

    private fun gps(box: Box,
                    detail: String): MetadataItem {
        return MetadataItem(MetadataCategory.Location, MetadataLabel.GPS, detail, box.end - box.start)
    }

    private fun item(box: Box,
                     tag: Pair<MetadataCategory, String>,
                     detail: String): MetadataItem {
        return MetadataItem(tag.first, tag.second, detail, box.end - box.start)
    }

    private fun unknown(box: Box,
                        type: String): MetadataItem {
        return MetadataItem(other, MetadataLabel.UNKNOWN_BOX, type, box.end - box.start)
    }

    // endregion Methods
}
