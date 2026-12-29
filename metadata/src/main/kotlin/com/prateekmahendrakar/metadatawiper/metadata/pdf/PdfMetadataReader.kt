package com.prateekmahendrakar.metadatawiper.metadata.pdf

import com.prateekmahendrakar.metadatawiper.metadata.MalformedFileException
import com.prateekmahendrakar.metadatawiper.metadata.MetadataCategory
import com.prateekmahendrakar.metadatawiper.metadata.MetadataItem
import com.prateekmahendrakar.metadatawiper.metadata.MetadataLabel
import com.prateekmahendrakar.metadatawiper.metadata.MetadataWarning
import com.prateekmahendrakar.metadatawiper.metadata.MetadataWarningKind
import com.prateekmahendrakar.metadatawiper.metadata.UnsupportedFileException
import com.prateekmahendrakar.metadatawiper.metadata.UnsupportedReason
import com.prateekmahendrakar.metadatawiper.metadata.jpeg.JpegHandler
import java.util.BitSet

/*
 * Lists the metadata in a PDF: the trailer's /Info and /ID, earlier versions left by
 * incremental saves, and whatever the objects reachable from the catalog hold (XMP, private
 * application data, page thumbnails, comment authors and dates, attachments and their dates,
 * EXIF in JPEG images). A signed document is refused, since cleaning would break it. The walk uses a visited set and an explicit stack, so shared and cyclic
 * references are read once and deep trees can't overflow the stack. Page content is never
 * decoded. One reader per document.
 */
class PdfMetadataReader(private val document: PdfDocument) {

    // region State

    private val infoLabels = mapOf("Author" to (MetadataCategory.People to MetadataLabel.AUTHOR),
                                   "Creator" to (MetadataCategory.Software to MetadataLabel.CREATOR_TOOL),
                                   "Producer" to (MetadataCategory.Software to MetadataLabel.PRODUCER),
                                   "Title" to (MetadataCategory.Other to MetadataLabel.TITLE),
                                   "Subject" to (MetadataCategory.Other to MetadataLabel.SUBJECT),
                                   "Keywords" to (MetadataCategory.Other to MetadataLabel.KEYWORDS),
                                   "CreationDate" to (MetadataCategory.DateTime to MetadataLabel.CREATION_TIME),
                                   "ModDate" to (MetadataCategory.DateTime to MetadataLabel.MODIFICATION_TIME))
    private val dateKeys = setOf("CreationDate", "ModDate")

    // Illustrator and Photoshop data, captured web pages' addresses, and the app that made a layer.
    private val privateDataKeys = setOf("PieceInfo", "SpiderInfo", "CreatorInfo")

    private val imageClassifier = PdfImageClassifier(document)
    private val jpegHandler = JpegHandler()

    private val commentAuthors = LinkedHashSet<String>()
    private val creationDates = LinkedHashSet<String>()
    private val modificationDates = LinkedHashSet<String>()
    private val attachments = mutableListOf<MetadataItem>()
    private val xmpItems = LinkedHashSet<MetadataItem>()
    private val photoLocations = LinkedHashSet<MetadataItem>()
    private var commentDateCount = 0
    private var privateDataCount = 0
    private var thumbnailCount = 0
    private var thumbnailBytes = 0L
    private var xmpCount = 0
    private var xmpBytes = 0L
    private var photoCount = 0
    private var photoBytes = 0L
    private var uncheckedImageCount = 0

    private companion object {
        const val MAX_DETAIL_LENGTH = 200
        const val MAX_XMP_SIZE = 4 * 1024 * 1024
        const val SIGNATURES_EXIST = 1L
    }

    // endregion State

    // region Methods

    // [checksImageData] reads each JPEG to its end, as cleaning does, to count those that can't be cleaned in full.
    fun read(checksImageData: Boolean = false): PdfInspection {
        val catalog = document.dictionary(document.trailer["Root"]) ?: throw MalformedFileException("No document catalog")
        val form = document.dictionary(catalog["AcroForm"])
        refuseIfSigned(form)
        walk(document.trailer["Root"], checksImageData)

        val items = mutableListOf<MetadataItem>()
        if (document.revisionCount > 1) {
            items += MetadataItem(MetadataCategory.Other, MetadataLabel.EARLIER_VERSIONS, (document.revisionCount - 1).toString())
        }
        items += infoItems()
        documentIdItem()?.let { items += it }
        if (xmpCount > 0) {
            items += MetadataItem(MetadataCategory.Other, MetadataLabel.XMP, xmpCount.toString(), xmpBytes)
            items += xmpItems
        }
        items += commentAuthors.map { MetadataItem(MetadataCategory.People, MetadataLabel.COMMENT_AUTHOR, it) }
        if (commentDateCount > 0) {
            items += MetadataItem(MetadataCategory.DateTime, MetadataLabel.COMMENT_DATES, commentDateCount.toString())
        }
        items += creationDates.map { MetadataItem(MetadataCategory.DateTime, MetadataLabel.CREATION_TIME, it) }
        items += modificationDates.map { MetadataItem(MetadataCategory.DateTime, MetadataLabel.MODIFICATION_TIME, it) }
        if (privateDataCount > 0) {
            items += MetadataItem(MetadataCategory.Other, MetadataLabel.PRIVATE_APPLICATION_DATA, privateDataCount.toString())
        }
        if (thumbnailCount > 0) {
            items += MetadataItem(MetadataCategory.Thumbnail, MetadataLabel.PAGE_THUMBNAILS, thumbnailCount.toString(), thumbnailBytes)
        }
        items += attachments.distinct()
        if (photoCount > 0) {
            items += MetadataItem(MetadataCategory.Other, MetadataLabel.PHOTO_METADATA, photoCount.toString(), photoBytes)
            items += photoLocations
        }
        document.trailingData?.let {
            items += MetadataItem(MetadataCategory.EmbeddedMedia, MetadataLabel.END_OF_FILE_DATA, byteSize = it.length)
        }
        val warnings = mutableListOf<MetadataWarning>()
        if (form != null && form.containsKey("XFA")) {
            warnings += MetadataWarning(MetadataWarningKind.XfaFormKept)
        }
        if (attachments.isNotEmpty()) {
            warnings += MetadataWarning(MetadataWarningKind.AttachmentsKept)
        }
        return PdfInspection(items.distinct(),
                             warnings,
                             countPages(catalog),
                             document.revisionCount,
                             document.reconstructed,
                             uncheckedImageCount)
    }

    private fun walk(root: PdfObject?,
                     checksImageData: Boolean) {
        val visited = BitSet()
        val pending = ArrayDeque<PdfObject>()
        root?.let { pending.addLast(it) }
        while (pending.isNotEmpty()) {
            var value = pending.removeLast()
            if (value is PdfReference) {
                if (visited.get(value.number)) {
                    continue
                }
                visited.set(value.number)
                value = document.resolve(value) ?: continue
            }
            when (value) {
                is PdfDictionary -> {
                    visitDictionary(value)
                    pending.addAll(value.entries.values)
                }
                is PdfStream -> {
                    visitDictionary(value.dictionary)
                    visitStream(value, checksImageData)
                    pending.addAll(value.dictionary.entries.values)
                }
                is PdfArray -> pending.addAll(value.items)
                else -> Unit
            }
        }
    }

    private fun visitDictionary(dictionary: PdfDictionary) {
        if (privateDataKeys.any { dictionary.containsKey(it) }) {
            privateDataCount++
        }
        text(dictionary["LastModified"])?.let { modificationDates += PdfText.formatDate(it) }

        val thumbnail = document.resolve(dictionary["Thumb"]) as? PdfStream
        if (thumbnail != null) {
            thumbnailCount++
            thumbnailBytes += thumbnail.data.length
        }

        if (PdfAnnotations.isMarkup(dictionary)) {
            text(dictionary["T"])?.let { commentAuthors += it.take(MAX_DETAIL_LENGTH) }
            if (dictionary.containsKey("M") || dictionary.containsKey("CreationDate")) {
                commentDateCount++
            }
        } else {
            // An attached file's /Params says when the file was made and last changed.
            text(dictionary["CreationDate"])?.let { creationDates += PdfText.formatDate(it) }
            text(dictionary["ModDate"])?.let { modificationDates += PdfText.formatDate(it) }
        }
        if (dictionary.nameOf("FT") == "Sig" && (document.resolve(dictionary["V"]) ?: PdfNull) != PdfNull) {
            throw UnsupportedFileException(UnsupportedReason.Signed, "The PDF has a signed signature field")
        }
        if (dictionary.containsKey("EF")) {
            attachments += attachmentItem(dictionary)
        }
    }

    private fun visitStream(stream: PdfStream,
                            checksImageData: Boolean) {
        val dictionary = stream.dictionary
        val subtype = dictionary.nameOf("Subtype")
        val type = dictionary.nameOf("Type")
        if (subtype == "XML" && (type == null || type == "Metadata")) {
            readXmp(stream)
        }
        when (imageClassifier.kindOf(stream)) {
            PdfImageKind.Jpeg -> {
                readJpeg(stream)
                if (checksImageData && canBeCleanedInFull(stream) == false) {
                    uncheckedImageCount++
                }
            }
            PdfImageKind.Unchecked -> uncheckedImageCount++
            PdfImageKind.WithoutMetadata, PdfImageKind.NotAnImage -> Unit
        }
    }

    // An XMP packet that can't be decoded is still removed; it just can't be summarized.
    private fun readXmp(stream: PdfStream) {
        val packet = if (stream.data.length > MAX_XMP_SIZE) {
            null
        } else {
            try {
                PdfStreamDecoder.decode(document.input, stream, document::resolve)
            } catch (_: MalformedFileException) {
                null
            } catch (_: UnsupportedFileException) {
                null
            }
        }
        val properties = packet?.let { XmpSummaryReader.read(it) }
        // A packet holding only the PDF/A claim, as a cleaned PDF/A keeps, identifies nothing.
        if (properties.isNullOrEmpty() == false && properties.all { it.namespace == PdfaIdentification.NAMESPACE }) {
            return
        }
        xmpCount++
        xmpBytes += stream.data.length
        properties?.let { xmpItems += XmpItems.of(it) }
    }

    // Color profiles are kept by the user's setting; everything else in the JPEG's headers goes.
    private fun readJpeg(stream: PdfStream) {
        val found = try {
            jpegHandler.inspectHeaders(document.input.slice(stream.data)).items
        } catch (_: MalformedFileException) {
            return
        }
        val removable = found.filter { it.category != MetadataCategory.ColorProfile }
        if (removable.isEmpty()) {
            return
        }
        photoCount++
        photoBytes += removable.sumOf { it.byteSize }
        photoLocations += removable.filter { it.category == MetadataCategory.Location }
    }

    private fun canBeCleanedInFull(stream: PdfStream): Boolean {
        return try {
            jpegHandler.inspect(document.input.slice(stream.data))
            true
        } catch (_: MalformedFileException) {
            false
        }
    }

    // A file specification with an embedded file: its name, and its size from /Params or the stream.
    private fun attachmentItem(fileSpecification: PdfDictionary): MetadataItem {
        val name = text(fileSpecification["UF"]) ?: text(fileSpecification["F"]) ?: ""
        val embedded = document.dictionary(fileSpecification["EF"])
        val file = document.resolve(embedded?.get("UF") ?: embedded?.get("F")) as? PdfStream
        val parameters = document.dictionary(file?.dictionary?.get("Params"))
        val declaredSize = (document.resolve(parameters?.get("Size")) as? PdfNumber)?.toLongOrNull()
        return MetadataItem(MetadataCategory.Attachment,
                            MetadataLabel.ATTACHED_FILE,
                            name.take(MAX_DETAIL_LENGTH),
                            declaredSize ?: file?.data?.length ?: 0)
    }

    private fun infoItems(): List<MetadataItem> {
        val info = document.dictionary(document.trailer["Info"]) ?: return emptyList()
        val items = mutableListOf<MetadataItem>()
        for ([key, raw] in info.entries) {
            val value = document.resolve(raw)
            val text = when (value) {
                is PdfString -> PdfText.decode(value.bytes)
                is PdfName -> value.value
                is PdfNumber -> value.text
                is PdfBoolean -> value.value.toString()
                else -> continue
            }
            if (text.isEmpty()) {
                continue
            }
            val [category, label] = infoLabels[key.value] ?: (MetadataCategory.Other to key.value)
            val detail = if (key.value in dateKeys) PdfText.formatDate(text) else text.take(MAX_DETAIL_LENGTH)
            items += MetadataItem(category, label, detail, ((value as? PdfString)?.bytes?.size ?: 0).toLong())
        }
        return items
    }

    // The first half of the trailer's /ID: writers derive it from the time, the path and the contents.
    private fun documentIdItem(): MetadataItem? {
        val id = document.resolve(document.trailer["ID"]) as? PdfArray ?: return null
        val first = document.resolve(id.items.firstOrNull()) as? PdfString ?: return null
        if (first.bytes.isEmpty() || PdfDocumentId.isDerivedFromContent(document, id)) {
            return null
        }
        val hex = first.bytes.joinToString("") { "%02x".format(it.toInt() and 0xFF) }
        return MetadataItem(MetadataCategory.Other, MetadataLabel.DOCUMENT_ID, hex.take(MAX_DETAIL_LENGTH))
    }

    /*
     * Any rewrite breaks a signature (decision 5). SignaturesExist (bit 1 of /SigFlags) says
     * so for the whole form; a signed field without it is caught during the walk.
     */
    private fun refuseIfSigned(form: PdfDictionary?) {
        val flags = (document.resolve(form?.get("SigFlags")) as? PdfNumber)?.toLongOrNull() ?: return
        if (flags and SIGNATURES_EXIST != 0L) {
            throw UnsupportedFileException(UnsupportedReason.Signed, "The PDF's form says it holds signatures")
        }
    }

    // Leaves of the page tree, counted rather than trusted from /Count.
    private fun countPages(catalog: PdfDictionary): Int {
        val visited = BitSet()
        val pending = ArrayDeque<PdfObject>()
        catalog["Pages"]?.let { pending.addLast(it) }
        var count = 0
        while (pending.isNotEmpty()) {
            var value = pending.removeLast()
            if (value is PdfReference) {
                if (visited.get(value.number)) {
                    continue
                }
                visited.set(value.number)
                value = document.resolve(value) ?: continue
            }
            val node = value as? PdfDictionary ?: continue
            val kids = document.resolve(node["Kids"]) as? PdfArray
            when {
                node.nameOf("Type") == "Page" -> count++
                kids != null -> pending.addAll(kids.items.asReversed())
                node.nameOf("Type") != "Pages" -> count++
            }
        }
        return count
    }

    private fun text(value: PdfObject?): String? {
        val string = document.resolve(value) as? PdfString ?: return null
        return PdfText.decode(string.bytes).ifEmpty { null }
    }

    // endregion Methods
}
