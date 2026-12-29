package com.prateekmahendrakar.metadatawiper.metadata.heif

import com.prateekmahendrakar.metadatawiper.metadata.MalformedFileException
import com.prateekmahendrakar.metadatawiper.metadata.MetadataCategory
import com.prateekmahendrakar.metadatawiper.metadata.MetadataItem
import com.prateekmahendrakar.metadatawiper.metadata.MetadataLabel
import com.prateekmahendrakar.metadatawiper.metadata.MetadataWarning
import com.prateekmahendrakar.metadatawiper.metadata.MetadataWarningKind
import com.prateekmahendrakar.metadatawiper.metadata.StripOptions
import com.prateekmahendrakar.metadatawiper.metadata.io.BinaryReader
import com.prateekmahendrakar.metadatawiper.metadata.io.BlankedRange
import com.prateekmahendrakar.metadatawiper.metadata.io.FileSpan
import com.prateekmahendrakar.metadatawiper.metadata.isobmff.Box
import com.prateekmahendrakar.metadatawiper.metadata.isobmff.BoxReader
import com.prateekmahendrakar.metadatawiper.metadata.isobmff.FreedBox
import com.prateekmahendrakar.metadatawiper.metadata.isobmff.ItemLocation
import com.prateekmahendrakar.metadatawiper.metadata.movie.MovieStripPlanner
import com.prateekmahendrakar.metadatawiper.metadata.tiff.ExifBlockInspector
import java.nio.ByteOrder

/*
 * Works out what a HEIF or AVIF file holds and which bytes a strip overwrites. Nothing moves:
 * metadata payloads are blanked where they are, and boxes that can't be blanked meaningfully
 * become `free` boxes of the same size, so every `iloc` offset stays valid. The one exception
 * is the end of the file, where removed boxes can be cut off (see outputLength).
 *
 * Image items and the properties needed to render them are kept. Anything kept that can carry
 * identifying data but can't be removed safely is named in a warning rather than reported as
 * an item, because a reported item that survives a strip fails verification.
 */
class HeifStripPlanner(private val reader: BinaryReader,
                       private val options: StripOptions) {

    // region State

    private val boxReader = BoxReader(reader)
    private val pictures = HeifPictureScanner(reader)

    private val items = mutableListOf<MetadataItem>()
    private val warnings = linkedSetOf<MetadataWarning>()
    private val blanked = mutableListOf<BlankedRange>()
    private val sampleBlanked = mutableListOf<BlankedRange>()
    private val imageData = mutableListOf<FileSpan>()
    private val removedTopLevel = mutableSetOf<Box>()
    private var hasMovie = false
    private var hasUnlocatedImageData = false
    private var hasIndirectImageData = false

    private val keptTopLevelTypes = setOf(FTYP, META, MDAT, FREE, SKIP)

    private val structuralMetaTypes = setOf("pitm", "iloc", "iinf", "iref", "iprp", "idat", "dinf", "grpl", FREE, SKIP)

    private val imageItemTypes = setOf("hvc1", "hvt1", "lhv1", "av01", "avc1", "vvc1", "vvi1", "jpeg", "j2k1", "unci",
                                       "grid", "iovl", "iden", "tmap", "mski")

    // Properties that only describe how to decode or display the image.
    private val structuralPropertyTypes = setOf("lhvC", "av1C", "vvcC", "vvnC", "jpgC", "j2kH", "ispe",
                                                "pixi", "rloc", "clap", "irot", "imir", "lsel", "a1op", "a1lx", "auxC",
                                                "pasp", "clli", "mdcv", "cclv", "amve", "reve", "cmin", "cmex", "uncC",
                                                "cmpd", "cpat", "cloc", "splz", "sbpm", "snuc", "cdef", "iscl", "tols",
                                                "oinf", "elng", FREE, SKIP)

    // Full-box properties whose fields are all text or times, so zeroing them leaves an empty but valid property.
    private val descriptivePropertyItems = mapOf("udes" to (MetadataCategory.Other to MetadataLabel.IMAGE_DESCRIPTION_PROPERTY),
                                                 "altt" to (MetadataCategory.Other to MetadataLabel.ALTERNATIVE_TEXT),
                                                 "crtt" to (MetadataCategory.DateTime to MetadataLabel.CREATION_TIME),
                                                 "mdft" to (MetadataCategory.DateTime to MetadataLabel.MODIFICATION_TIME),
                                                 "itai" to (MetadataCategory.DateTime to MetadataLabel.TIMESTAMP))

    private val iccColorTypes = setOf("prof", "rICC")

    private val alphaAuxiliaryTypes = setOf("urn:mpeg:mpegB:cicp:systems:auxiliary:alpha", "urn:mpeg:hevc:2015:auxid:1")

    companion object {
        val THUMBNAIL_WARNING = MetadataWarning(MetadataWarningKind.ThumbnailKept)
        val AUXILIARY_WARNING = MetadataWarning(MetadataWarningKind.AuxiliaryImagesKept)

        private const val FTYP = "ftyp"
        private const val META = "meta"
        private const val MDAT = "mdat"
        private const val MOOV = "moov"
        private const val FREE = "free"
        private const val SKIP = "skip"
        private const val HDLR = "hdlr"
        private const val MINI = "mini"
        private const val MOTION_PHOTO_VIDEO = "mpvd"
        private const val XML = "xml "
        private const val BINARY_XML = "bxml"
        private const val COLR = "colr"
        private const val AUXC = "auxC"
        private const val THMB = "thmb"
        private const val AUXL = "auxl"

        private const val EXIF = "Exif"
        private const val MIME = "mime"
        private const val URI = "uri "
        private const val REGIONS = "rgan"
        private const val XMP_CONTENT_TYPE = "application/rdf+xml"

        private const val SPACE = 0x20.toByte()

        // After `hdlr`'s version and flags: a reserved field, the handler type, and 12 reserved bytes.
        private const val HANDLER_NAME_OFFSET = 20L
        private const val TYPE_SIZE = 4L
        private const val TIFF_HEADER_OFFSET_SIZE = 4L

        // Apple's layout: offset 6 to the TIFF header, "Exif\0\0", then an empty TIFF. Android rejects offsets below 6.
        private val exifBlank = byteArrayOf(0, 0, 0, 6, 0x45, 0x78, 0x69, 0x66, 0, 0,
                                            0x49, 0x49, 0x2A, 0, 8, 0, 0, 0, 0, 0, 0, 0, 0, 0)

        // An empty XMP document; the spaces that pad it to length are allowed after an XML root element.
        private val xmpBlank = "<x:xmpmeta xmlns:x=\"adobe:ns:meta/\"/>".toByteArray(Charsets.US_ASCII)
    }

    // endregion State

    // region Methods

    fun plan(): HeifStripPlan {
        val topLevel = boxReader.read(0, reader.size)
        if (topLevel.firstOrNull()?.type != FTYP) {
            throw MalformedFileException("HEIF file doesn't start with an 'ftyp' box")
        }
        val meta = HeifMetaReader(reader, boxReader).read(metaBox(topLevel))
        val mediaData = topLevel.filter { it.type == MDAT }.map { FileSpan(it.dataStart, it.end) }

        planTopLevel(topLevel, mediaData)
        planMetaChildren(meta)
        planItems(meta, mediaData)
        planProperties(meta)
        planReferences(meta)
        planPictures()
        planPadding(topLevel, meta)
        planGaps(mediaData + listOfNotNull(meta.idat).map { FileSpan(it.dataStart, it.end) })

        val blankedRanges = checkedBlanked()
        val outputLength = outputLength(topLevel)
        return HeifStripPlan(items.toList(), warnings.toList(), blankedRanges.filter { it.span.start < outputLength }, outputLength)
    }

    private fun metaBox(topLevel: List<Box>): Box {
        val metas = topLevel.filter { it.type == META }
        if (metas.isEmpty() && topLevel.any { it.type == MINI }) {
            throw MalformedFileException("Compact HEIF files (with a 'mini' box) aren't supported yet")
        }
        if (metas.size != 1) {
            throw MalformedFileException("HEIF file has ${metas.size} 'meta' boxes instead of one")
        }
        return metas.single()
    }

    // region Boxes

    private fun planTopLevel(topLevel: List<Box>,
                             mediaData: List<FileSpan>) {
        for (box in topLevel) {
            when (box.type) {
                in keptTopLevelTypes -> continue
                MOOV -> planMovie(box, mediaData)
                MOTION_PHOTO_VIDEO -> removeTopLevelBox(box, MetadataCategory.EmbeddedMedia, MetadataLabel.MOTION_PHOTO_VIDEO)
                else -> removeTopLevelBox(box, MetadataCategory.Other, MetadataLabel.UNKNOWN_BOX, box.type)
            }
        }
    }

    // An image sequence is a movie, so its `moov` gets the same treatment as a video's. The chunks count as image data.
    private fun planMovie(moov: Box,
                          mediaData: List<FileSpan>) {
        if (hasMovie) {
            throw MalformedFileException("HEIF file has more than one 'moov' box")
        }
        hasMovie = true
        val plan = MovieStripPlanner(reader).planMovieBox(moov, mediaData)
        items += plan.items
        warnings += plan.warnings
        blanked += plan.blanked
        sampleBlanked += plan.sampleBlanked
        imageData += plan.keptChunks
    }

    private fun planMetaChildren(meta: HeifMeta) {
        val unknownTypes = mutableSetOf<String>()
        for (box in meta.children) {
            when (box.type) {
                in structuralMetaTypes -> continue
                HDLR -> planHandlerName(box)
                XML, BINARY_XML -> removeBox(box, MetadataCategory.Other, MetadataLabel.XML_METADATA)
                else -> unknownTypes += box.type
            }
        }
        if (unknownTypes.isNotEmpty()) {
            warnings += MetadataWarning(MetadataWarningKind.UnknownBoxesKept, unknownTypes.toList())
        }
    }

    // Nothing reads it, and it's only ever a writer's own name.
    private fun planHandlerName(hdlr: Box) {
        val start = boxReader.fullBoxDataStart(hdlr) + HANDLER_NAME_OFFSET
        if (start < hdlr.end) {
            blanked += BlankedRange(FileSpan(start, hdlr.end))
        }
    }

    // Editors turn metadata into padding by renaming its box, which leaves its contents behind. An item stored there is still an item.
    private fun planPadding(topLevel: List<Box>,
                            meta: HeifMeta) {
        val boxes = (topLevel + meta.children + meta.properties.map { it.box }).filter { it.type == FREE || it.type == SKIP }
        for (box in boxes) {
            val range = BlankedRange(FileSpan(box.headerEnd, box.end))
            if (imageData.any { it.overlaps(range.span) } || range.isAlreadyBlank(reader)) {
                continue
            }
            blanked += range
            items += MetadataItem(MetadataCategory.Other, MetadataLabel.LEFTOVER_DATA, byteSize = range.span.length)
        }
    }

    /*
     * Bytes that no item or sequence sample uses are left over from an edit. They're only
     * blanked when everything that can point at them has been read; otherwise a warning says
     * they're there.
     */
    private fun planGaps(containers: List<FileSpan>) {
        val referenced = FileSpan.merged(imageData + blanked.map { it.span })
        val found = containers.flatMap { FileSpan.gaps(it, referenced) }.filter { BlankedRange(it).isAlreadyBlank(reader) == false }
        if (found.isEmpty()) {
            return
        }
        val size = found.sumOf { it.length }
        if (hasMovie || hasUnlocatedImageData || hasIndirectImageData) {
            warnings += MetadataWarning(MetadataWarningKind.UnreferencedDataKept, listOf(size.toString()))
            return
        }
        blanked += found.map { BlankedRange(it) }
        items += MetadataItem(MetadataCategory.Other, MetadataLabel.UNREFERENCED_DATA, byteSize = size)
    }

    private fun removeTopLevelBox(box: Box,
                                  category: MetadataCategory,
                                  label: String,
                                  detail: String = "") {
        removeBox(box, category, label, detail)
        removedTopLevel += box
    }

    private fun removeBox(box: Box,
                          category: MetadataCategory,
                          label: String,
                          detail: String = "") {
        items += MetadataItem(category, label, detail, box.end - box.start)
        blanked += FreedBox.ranges(box)
    }

    // endregion Boxes

    // region Items

    private fun planItems(meta: HeifMeta,
                          mediaData: List<FileSpan>) {
        val unknownTypes = mutableSetOf<String>()
        var namedItems = 0
        var nameBytes = 0L
        for (item in meta.items) {
            when (item.type) {
                EXIF -> planExif(metadataSpans(item, meta, mediaData))
                MIME -> planMime(item, metadataSpans(item, meta, mediaData))
                URI -> planOpaque(metadataSpans(item, meta, mediaData), MetadataCategory.Other, MetadataLabel.LINKED_DATA)
                REGIONS -> planOpaque(metadataSpans(item, meta, mediaData), MetadataCategory.People, MetadataLabel.REGION_ANNOTATIONS)
                in imageItemTypes -> planPicture(item, meta)
                else -> {
                    unknownTypes += item.type
                    imageData += imageSpans(item, meta)
                }
            }

            // Names never affect decoding. Spaces, not zeros, keep the next string in the entry where it was.
            val name = BlankedRange(item.name, fill = SPACE)
            blanked += name
            if (name.isAlreadyBlank(reader) == false) {
                namedItems++
                nameBytes += item.name.length
            }
        }

        if (namedItems > 0) {
            items += MetadataItem(MetadataCategory.Other, MetadataLabel.ITEM_NAMES, namedItems.toString(), nameBytes)
        }
        if (unknownTypes.isNotEmpty()) {
            warnings += MetadataWarning(MetadataWarningKind.UnknownItemTypesKept, unknownTypes.toList())
        }
    }

    private fun planPicture(item: HeifItem,
                            meta: HeifMeta) {
        val spans = imageSpans(item, meta)
        imageData += spans
        val indices = meta.associations.filter { it.itemId == item.id }.map { it.propertyIndex }.toSet()
        pictures.scan(item.type, spans, meta.properties.filter { it.index in indices }.map { it.box })
    }

    private fun planPictures() {
        items += pictures.items()
        warnings += pictures.warnings
        sampleBlanked += pictures.blanked
    }

    private fun planExif(spans: List<FileSpan>) {
        val ranges = BlankedRange.across(spans, exifBlank)
        blanked += ranges
        if (ranges.all { it.isAlreadyBlank(reader) } == false) {
            items += inspectExif(spans)
        }
    }

    /*
     * HEIF readers take orientation from the `irot` and `imir` properties, which are kept, and
     * ignore the EXIF copy. Reporting that copy as removed would wrongly suggest the picture
     * will turn.
     */
    private fun inspectExif(spans: List<FileSpan>): List<MetadataItem> {
        val length = spans.sumOf { it.length }
        val block = MetadataItem(MetadataCategory.Other, MetadataLabel.EXIF_BLOCK, byteSize = length)
        if (spans.size != 1) {
            return listOf(block)
        }
        val span = spans.single()
        if (length < TIFF_HEADER_OFFSET_SIZE) {
            warnings += ExifBlockInspector.DAMAGED_WARNING
            return listOf(block)
        }
        reader.seek(span.start)
        reader.byteOrder = ByteOrder.BIG_ENDIAN
        val tiffOffset = reader.readU32()
        if (tiffOffset > length - TIFF_HEADER_OFFSET_SIZE) {
            warnings += ExifBlockInspector.DAMAGED_WARNING
            return listOf(block)
        }

        val tiffStart = span.start + TIFF_HEADER_OFFSET_SIZE + tiffOffset
        val exif = ExifBlockInspector.inspect(reader, tiffStart, span.end - tiffStart)
        if (exif.isDamaged) {
            warnings += ExifBlockInspector.DAMAGED_WARNING
        }
        return exif.items.filter { it.category != MetadataCategory.Orientation }
    }

    // Plain XMP becomes an empty XMP document; anything else, including compressed XMP, is zeroed.
    private fun planMime(item: HeifItem,
                         spans: List<FileSpan>) {
        val isXmp = item.contentType == XMP_CONTENT_TYPE
        val ranges = if (isXmp && item.contentEncoding.isEmpty()) {
            BlankedRange.across(spans, xmpBlank, SPACE)
        } else {
            BlankedRange.across(spans)
        }
        blanked += ranges
        if (ranges.all { it.isAlreadyBlank(reader) }) {
            return
        }
        items += if (isXmp) {
            MetadataItem(MetadataCategory.Other, MetadataLabel.XMP, byteSize = spans.sumOf { it.length })
        } else {
            MetadataItem(MetadataCategory.Other, MetadataLabel.EMBEDDED_DATA, item.contentType, spans.sumOf { it.length })
        }
    }

    // An all-zero region item is a valid one with no regions.
    private fun planOpaque(spans: List<FileSpan>,
                           category: MetadataCategory,
                           label: String) {
        val ranges = BlankedRange.across(spans)
        blanked += ranges
        if (ranges.all { it.isAlreadyBlank(reader) } == false) {
            items += MetadataItem(category, label, byteSize = spans.sumOf { it.length })
        }
    }

    // A metadata item's bytes must be in this file, inside `mdat` or `idat`, so blanking them can't damage the structure.
    private fun metadataSpans(item: HeifItem,
                              meta: HeifMeta,
                              mediaData: List<FileSpan>): List<FileSpan> {
        val location = meta.locations[item.id] ?: return emptyList()
        if (location.dataReferenceIndex != 0) {
            throw MalformedFileException("HEIF metadata item ${item.id} is stored in another file, which isn't supported")
        }
        val container = when (location.constructionMethod) {
            ItemLocation.FILE_OFFSET -> FileSpan(0, reader.size)
            ItemLocation.IDAT_OFFSET -> meta.idat?.let { FileSpan(it.dataStart, it.end) }
                                        ?: throw MalformedFileException("HEIF metadata item ${item.id} is in a missing 'idat' box")
            else -> throw MalformedFileException("HEIF metadata item ${item.id} uses construction method " +
                                                 "${location.constructionMethod}, which isn't supported")
        }
        val spans = resolve(location, container)
                    ?: throw MalformedFileException("HEIF metadata item ${item.id} lies outside its data")
        val allowed = if (location.constructionMethod == ItemLocation.IDAT_OFFSET) listOf(container) else mediaData
        if (spans.any { span -> allowed.none { it.contains(span) } }) {
            throw MalformedFileException("HEIF metadata item ${item.id} lies outside the media data")
        }
        return spans
    }

    // Best effort: an image item that can't be located is copied as-is, and only matters for the overlap check.
    private fun imageSpans(item: HeifItem,
                           meta: HeifMeta): List<FileSpan> {
        val location = meta.locations[item.id] ?: return emptyList()
        if (location.dataReferenceIndex != 0) {
            hasIndirectImageData = true
            return emptyList()
        }
        val container = when (location.constructionMethod) {
            ItemLocation.FILE_OFFSET -> FileSpan(0, reader.size)
            ItemLocation.IDAT_OFFSET -> meta.idat?.let { FileSpan(it.dataStart, it.end) } ?: return emptyList()
            else -> {
                hasIndirectImageData = true
                return emptyList()
            }
        }
        val spans = resolve(location, container)
        if (spans == null) {
            hasUnlocatedImageData = true
        }
        return spans ?: emptyList()
    }

    // Null when an extent falls outside [container]. Written to avoid overflow with 64-bit offsets.
    private fun resolve(location: ItemLocation,
                        container: FileSpan): List<FileSpan>? {
        return location.extents.map { extent ->
            val available = container.length
            if (location.baseOffset > available || extent.offset > available - location.baseOffset) {
                return null
            }
            val start = container.start + location.baseOffset + extent.offset
            val length = if (extent.length == 0L) container.end - start else extent.length
            if (length > container.end - start) {
                return null
            }
            FileSpan(start, start + length)
        }
    }

    // endregion Items

    // region Properties

    private fun planProperties(meta: HeifMeta) {
        val unknownTypes = mutableSetOf<String>()
        for (property in meta.properties) {
            val box = property.box
            when (box.type) {
                COLR -> planColor(property, meta)
                in descriptivePropertyItems -> planDescriptive(box)
                in HeifPictureScanner.configurationTypes -> pictures.scanConfiguration(box)
                in structuralPropertyTypes -> continue
                else -> unknownTypes += box.type
            }
        }
        if (unknownTypes.isNotEmpty()) {
            warnings += MetadataWarning(MetadataWarningKind.UnknownPropertiesKept, unknownTypes.toList())
        }
    }

    /*
     * An ICC profile is removed by turning its `colr` box into `free`, so the property indices
     * `ipma` uses don't shift. A reader would refuse an image whose essential property it
     * doesn't understand, so the essential flag on the profile is cleared too.
     */
    private fun planColor(property: HeifProperty,
                           meta: HeifMeta) {
        if (property.subtype !in iccColorTypes) {
            return
        }
        val box = property.box
        items += MetadataItem(MetadataCategory.ColorProfile, MetadataLabel.ICC_PROFILE, byteSize = box.end - box.dataStart - TYPE_SIZE)
        if (options.keepColorProfile) {
            return
        }
        blanked += FreedBox.ranges(box)
        for (association in meta.associations) {
            if (association.propertyIndex == property.index && association.isEssential) {
                val span = FileSpan(association.flagOffset, association.flagOffset + 1)
                blanked += BlankedRange(span, byteArrayOf((association.flagByte and 0x7F).toByte()))
            }
        }
    }

    private fun planDescriptive(box: Box) {
        val range = BlankedRange(FileSpan(boxReader.fullBoxDataStart(box), box.end))
        blanked += range
        if (range.isAlreadyBlank(reader) == false) {
            val [category, label] = descriptivePropertyItems.getValue(box.type)
            items += MetadataItem(category, label, byteSize = range.span.length)
        }
    }

    // endregion Properties

    private fun planReferences(meta: HeifMeta) {
        for (reference in meta.references) {
            when (reference.type) {
                THMB -> warnings += THUMBNAIL_WARNING
                AUXL -> if (isAlpha(reference.fromId, meta) == false) warnings += AUXILIARY_WARNING
            }
        }
    }

    private fun isAlpha(itemId: Long,
                        meta: HeifMeta): Boolean {
        val indices = meta.associations.filter { it.itemId == itemId }.map { it.propertyIndex }.toSet()
        return meta.properties.any { it.index in indices && it.box.type == AUXC && it.subtype in alphaAuxiliaryTypes }
    }

    /*
     * Overlapping overwrites would depend on order, and overwriting image data would corrupt the
     * picture. The ranges inside sequence samples and pictures are the one exception, since only
     * user data is overwritten there.
     */
    private fun checkedBlanked(): List<BlankedRange> {
        val sorted = blanked.filter { it.span.length > 0 }.sortedBy { it.span.start }
        for ([previous, next] in sorted.zipWithNext()) {
            if (previous.span.overlaps(next.span)) {
                throw MalformedFileException("HEIF metadata at offset ${next.span.start} overlaps other metadata")
            }
        }
        val overlapped = FileSpan.firstOverlap(sorted.map { it.span }, imageData)
        if (overlapped != null) {
            throw MalformedFileException("HEIF metadata at offset ${overlapped.start} overlaps image data")
        }
        return (sorted + distinctSampleBlanked()).sortedBy { it.span.start }
    }

    // A sequence often shares its first sample with the still picture, so both find the same user data.
    private fun distinctSampleBlanked(): List<BlankedRange> {
        val distinct = sampleBlanked.distinctBy { it.span }.sortedBy { it.span.start }
        if (distinct.zipWithNext().any { [previous, next] -> previous.span.overlaps(next.span) }) {
            throw MalformedFileException("HEIF pictures overlap in part")
        }
        return distinct
    }

    /*
     * Removed top-level boxes at the very end of the file, with any `free`/`skip` padding among
     * them, are cut off instead of kept as zeroed `free` boxes, since a Motion Photo video can be
     * several megabytes. That's only safe when nothing points past the cut: a `moov` sample table
     * can point anywhere, and so can image data that couldn't be located.
     */
    private fun outputLength(topLevel: List<Box>): Long {
        if (hasMovie || hasUnlocatedImageData) {
            return reader.size
        }
        var cut = reader.size
        var cutsRemovedBox = false
        for (box in topLevel.asReversed()) {
            when {
                box in removedTopLevel -> cutsRemovedBox = true
                box.type == FREE || box.type == SKIP -> Unit
                else -> break
            }
            cut = box.start
        }
        if (cutsRemovedBox == false || imageData.any { it.end > cut }) {
            return reader.size
        }
        return cut
    }

    // endregion Methods
}
