package com.prateekmahendrakar.metadatawiper.metadata.pdf

import com.prateekmahendrakar.metadatawiper.metadata.MalformedFileException
import com.prateekmahendrakar.metadatawiper.metadata.MetadataCategory
import com.prateekmahendrakar.metadatawiper.metadata.MetadataWarning
import com.prateekmahendrakar.metadatawiper.metadata.MetadataWarningKind
import com.prateekmahendrakar.metadatawiper.metadata.UnsupportedFileException

/*
 * Decides what a cleaned PDF holds (plans §3.2). Only objects reachable from the catalog are
 * kept, which on its own drops /Info, earlier revisions, orphans and linearization data; the
 * cleaner drops the metadata keys along the way. Objects are numbered breadth-first from the
 * catalog as they're found, so the numbering depends only on what's kept and a second clean
 * numbers the same way. Every kept object is read here, so a damaged one fails the file
 * before anything is written.
 */
class PdfStripPlanner(private val document: PdfDocument) {

    // region State

    private val maxNumber = document.resolver.objectNumbers.maxOrNull() ?: 0
    private val newNumbers = IntArray(maxNumber + 1)
    private var sources = IntArray(INITIAL_CAPACITY)
    private var objectCount = 0
    private var minimalXmpNumber = 0
    private val jpegLengths = HashMap<Int, Int>()
    private var uncheckedImageCount = 0

    private val dctFilters = setOf(listOf("DCTDecode"), listOf("DCT"))
    private val imageFilters = setOf("DCTDecode", "DCT", "JPXDecode")

    // The JPEG 2000 signature box. A bare codestream has no boxes, so nowhere to keep metadata.
    private val jp2Signature = byteArrayOf(0, 0, 0, 0x0C, 0x6A, 0x50, 0x20, 0x20, 0x0D, 0x0A, 0x87.toByte(), 0x0A)

    private companion object {
        const val INITIAL_CAPACITY = 1024
    }

    // endregion State

    // region Methods

    fun plan(): PdfStripPlan {
        // Reading the metadata first also refuses signed documents before anything else is done.
        val inspection = PdfMetadataReader(document).read()
        val root = document.trailer["Root"] as? PdfReference ?: throw MalformedFileException("/Root isn't an indirect object")
        val catalog = document.dictionary(root) ?: throw MalformedFileException("No document catalog")
        val pdfa = pdfaOf(catalog)
        val cleaner = PdfObjectCleaner(root.number, addsMinimalXmp = pdfa != null)

        allocate(root)
        var next = 1
        while (next <= objectCount) {
            val source = sources[next]
            if (source >= 0) {
                visit(next, cleaner.clean(source, document.resolve(PdfReference(source, 0)) ?: PdfNull))
            }
            next++
        }

        val warnings = mutableListOf<MetadataWarning>()
        val form = document.dictionary(catalog["AcroForm"])
        if (form != null && form.containsKey("XFA")) {
            warnings += MetadataWarning(MetadataWarningKind.XfaFormKept)
        }
        if (inspection.items.any { it.category == MetadataCategory.Attachment }) {
            warnings += MetadataWarning(MetadataWarningKind.AttachmentsKept)
        }
        return PdfStripPlan(document.version,
                            cleaner,
                            sources,
                            objectCount,
                            newNumbers,
                            pdfa?.toXmp(),
                            minimalXmpNumber,
                            jpegLengths,
                            document.resolver.hasCompressedObjects,
                            inspection.items,
                            warnings,
                            uncheckedImageCount)
    }

    // Numbers every reference in [value] that isn't numbered yet, in the order they're written.
    private fun visit(newNumber: Int,
                      value: PdfObject) {
        val pending = ArrayDeque<PdfObject>()
        pending.addLast(value)
        while (pending.isNotEmpty()) {
            when (val item = pending.removeLast()) {
                is PdfReference -> allocate(item)
                is PdfArray -> item.items.asReversed().forEach(pending::addLast)
                is PdfDictionary -> item.entries.values.reversed().forEach(pending::addLast)
                is PdfStream -> item.dictionary.entries.values.reversed().forEach(pending::addLast)
                else -> Unit
            }
        }
        if (value is PdfStream) {
            planImage(newNumber, value.dictionary)
        }
    }

    // A reference to a missing or free object stays unnumbered, and is written as null.
    private fun allocate(reference: PdfReference) {
        if (reference == PdfObjectCleaner.MINIMAL_XMP) {
            if (minimalXmpNumber == 0) {
                minimalXmpNumber = add(PdfStripPlan.MINIMAL_XMP_SOURCE)
            }
            return
        }
        val number = reference.number
        if (number !in 1..maxNumber || newNumbers[number] != 0) {
            return
        }
        val entry = document.resolver.entryOf(number)
        if (entry == null || entry == PdfFreeEntry) {
            return
        }
        newNumbers[number] = add(number)
    }

    private fun add(source: Int): Int {
        objectCount++
        if (objectCount >= sources.size) {
            sources = sources.copyOf(sources.size * 2)
        }
        sources[objectCount] = source
        return objectCount
    }

    /*
     * A plain JPEG is cleaned by the writer, whose output length isn't known in advance, so it
     * gets an indirect /Length numbered right after the image's own references. JPEG 2000
     * files and filter chains holding a JPEG can carry metadata this app doesn't read.
     */
    private fun planImage(newNumber: Int,
                          dictionary: PdfDictionary) {
        if ((document.resolve(dictionary["Subtype"]) as? PdfName)?.value != "Image") {
            return
        }
        val filters = filtersOf(dictionary)
        when {
            filters in dctFilters -> jpegLengths[newNumber] = add(PdfStripPlan.JPEG_LENGTH_SOURCE)
            filters == listOf("JPXDecode") -> if (startsWithJp2Signature(newNumber)) {
                uncheckedImageCount++
            }
            filters.any { it in imageFilters } -> uncheckedImageCount++
        }
    }

    private fun startsWithJp2Signature(newNumber: Int): Boolean {
        val stream = document.resolve(PdfReference(sources[newNumber], 0)) as? PdfStream ?: return false
        if (stream.data.length < jp2Signature.size) {
            return false
        }
        return document.input.readBytes(stream.data.start, jp2Signature.size).contentEquals(jp2Signature)
    }

    private fun filtersOf(dictionary: PdfDictionary): List<String> {
        return when (val filter = document.resolve(dictionary["Filter"])) {
            is PdfName -> listOf(filter.value)
            is PdfArray -> filter.items.mapNotNull { (document.resolve(it) as? PdfName)?.value }
            else -> emptyList()
        }
    }

    // The catalog XMP's PDF/A claim; an XMP that can't be read makes none.
    private fun pdfaOf(catalog: PdfDictionary): PdfaIdentification? {
        val stream = document.resolve(catalog["Metadata"]) as? PdfStream ?: return null
        val packet = try {
            PdfStreamDecoder.decode(document.input, stream, document::resolve)
        } catch (_: MalformedFileException) {
            return null
        } catch (_: UnsupportedFileException) {
            return null
        }
        return PdfaIdentification.of(XmpSummaryReader.read(packet))
    }

    // endregion Methods
}
