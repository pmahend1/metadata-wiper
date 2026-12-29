package com.prateekmahendrakar.metadatawiper.metadata.pdf

import com.prateekmahendrakar.metadatawiper.metadata.MalformedFileException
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

    private val imageClassifier = PdfImageClassifier(document)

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
                            inspection.warnings,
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
            planImage(newNumber, value)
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
     * gets an indirect /Length numbered right after the image's own references.
     */
    private fun planImage(newNumber: Int,
                          stream: PdfStream) {
        when (imageClassifier.kindOf(stream)) {
            PdfImageKind.Jpeg -> jpegLengths[newNumber] = add(PdfStripPlan.JPEG_LENGTH_SOURCE)
            PdfImageKind.Unchecked -> uncheckedImageCount++
            PdfImageKind.WithoutMetadata, PdfImageKind.NotAnImage -> Unit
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
