package com.prateekmahendrakar.metadatawiper.metadata.pdf

import com.prateekmahendrakar.metadatawiper.metadata.FormatDetector
import com.prateekmahendrakar.metadatawiper.metadata.MalformedFileException
import com.prateekmahendrakar.metadatawiper.metadata.UnsupportedFileException
import com.prateekmahendrakar.metadatawiper.metadata.UnsupportedReason
import com.prateekmahendrakar.metadatawiper.metadata.io.FileSpan
import java.nio.channels.SeekableByteChannel

/*
 * Opens a PDF through its `startxref` and `/Prev` chain, and falls back to reconstruction
 * when that chain can't be read or doesn't lead to a catalog. An encrypted file is refused
 * before any object is read, because its strings and streams can't be read without the key.
 */
class PdfDocumentReader(private val channel: SeekableByteChannel) {

    // region State

    private val input = PdfInput(channel)

    private companion object {
        const val TAIL_SIZE = 1024L

        // How far back from the end `startxref` is looked for, when junk follows the last `%%EOF`.
        const val MAX_TAIL_SEARCH = 1024L * 1024

        private val startXrefKeyword = "startxref".toByteArray(Charsets.US_ASCII)
        private val endOfFileMarker = "%%EOF".toByteArray(Charsets.US_ASCII)
        private val xrefKeyword = "xref".toByteArray(Charsets.US_ASCII)
        private val endStreamKeyword = "endstream".toByteArray(Charsets.US_ASCII)
        private val versionPattern = Regex("%PDF-(\\d\\.\\d)")
    }

    // endregion State

    // region Methods

    fun read(): PdfDocument {
        val headerOffset = FormatDetector.findPdfHeader(channel)
        if (headerOffset < 0) {
            throw MalformedFileException("No %PDF- header")
        }
        val version = readVersion(headerOffset)
        val markers = endOfFileMarkers()

        val fromXref = readCrossReference(headerOffset)
        var startXref = fromXref?.offset
        val crossReference = fromXref?.crossReference ?: PdfReconstructor(input).reconstruct()
        refuseIfEncrypted(crossReference.trailer)
        var resolver = PdfObjectResolver(input, crossReference.entries, headerOffset)
        var trailer = crossReference.trailer
        var reconstructed = fromXref == null

        // A cross-reference that reads cleanly but doesn't lead to a catalog is as good as missing.
        if (hasCatalog(resolver, trailer) == false) {
            if (reconstructed) {
                throw MalformedFileException("/Root doesn't lead to a document catalog")
            }
            val rebuilt = PdfReconstructor(input).reconstruct()
            refuseIfEncrypted(rebuilt.trailer)
            resolver = PdfObjectResolver(input, rebuilt.entries, headerOffset)
            trailer = rebuilt.trailer
            reconstructed = true
            startXref = null
            if (hasCatalog(resolver, trailer) == false) {
                throw MalformedFileException("/Root doesn't lead to a document catalog")
            }
        }

        val revisions = revisionCount(fromXref?.crossReference?.sectionCount ?: 0, countedMarkers(markers), isLinearized(headerOffset))
        return PdfDocument(input,
                           version,
                           headerOffset,
                           trailer,
                           resolver,
                           revisions,
                           reconstructed,
                           trailingData(markers.lastOrNull()),
                           startXref)
    }

    private fun readVersion(headerOffset: Long): String {
        val header = String(input.readBytes(headerOffset, minOf(16L, input.size - headerOffset).toInt()), Charsets.ISO_8859_1)
        return versionPattern.find(header)?.groupValues?.get(1) ?: throw MalformedFileException("No PDF version in the header")
    }

    // Null when there's no usable chain, so the caller reconstructs. A refusal (unsupported filter) isn't a damaged chain.
    private fun readCrossReference(headerOffset: Long): LocatedCrossReference? {
        val startXref = findStartXref() ?: return null
        val candidates = if (headerOffset > 0) listOf(startXref, startXref + headerOffset) else listOf(startXref)
        for (offset in candidates) {
            try {
                return LocatedCrossReference(PdfCrossReferenceReader(input).read(offset), offset)
            } catch (_: MalformedFileException) {
                continue
            }
        }
        return null
    }

    private fun findStartXref(): Long? {
        var keyword = input.lastIndexOf(startXrefKeyword, input.size - TAIL_SIZE, input.size)
        if (keyword < 0) {
            keyword = input.lastIndexOf(startXrefKeyword, input.size - MAX_TAIL_SEARCH, input.size - TAIL_SIZE + startXrefKeyword.size)
        }
        if (keyword < 0) {
            return null
        }
        val lexer = PdfLexer(input, keyword + startXrefKeyword.size)
        return lexer.next().asUnsignedInteger()
    }

    private fun refuseIfEncrypted(trailer: PdfDictionary) {
        val encrypt = trailer["Encrypt"]
        if (encrypt != null && encrypt != PdfNull) {
            throw UnsupportedFileException(UnsupportedReason.Encrypted, "The PDF is encrypted")
        }
    }

    private fun hasCatalog(resolver: PdfObjectResolver,
                           trailer: PdfDictionary): Boolean {
        // Some writers leave out the catalog's /Type, but never its page tree.
        return try {
            val root = resolver.resolve(trailer["Root"]) as? PdfDictionary ?: return false
            root.nameOf("Type") == "Catalog" || root.containsKey("Pages")
        } catch (_: MalformedFileException) {
            false
        }
    }

    private fun endOfFileMarkers(): List<Long> {
        val markers = mutableListOf<Long>()
        input.scan(endOfFileMarker, 0) {
            markers += it
            markers.size < PdfLimits.MAX_XREF_SECTIONS
        }
        return markers
    }

    /*
     * A marker counts as the end of a saved version when the file ends after it or another
     * version starts: an object, a table or another comment. One inside an attached PDF
     * stored uncompressed is followed by that stream's `endstream`, so it doesn't count.
     */
    private fun countedMarkers(markers: List<Long>): Int {
        return markers.count {
            var position = it + endOfFileMarker.size
            while (PdfSyntax.isWhiteSpace(input.byteAt(position))) {
                position++
            }
            val next = input.byteAt(position)
            when {
                next < 0 -> true
                input.startsWith(position, endStreamKeyword) -> false
                PdfSyntax.isDigit(next) || next == '%'.code -> true
                else -> input.startsWith(position, xrefKeyword)
            }
        }
    }

    /*
     * Each incremental save adds a cross-reference section and a `%%EOF`, so whichever count
     * is higher is the number of versions (a writer may skip one or the other). A linearized
     * file has an extra first-page section and marker without being an extra version.
     */
    private fun revisionCount(sectionCount: Int,
                              markerCount: Int,
                              linearized: Boolean): Int {
        val saves = maxOf(sectionCount, markerCount)
        val versions = if (linearized && saves >= 2) saves - 1 else saves
        return maxOf(1, versions)
    }

    // The linearization dictionary is the first object in the file, when there is one.
    private fun isLinearized(headerOffset: Long): Boolean {
        val lexer = PdfLexer(input, headerOffset)
        lexer.skipWhiteSpaceAndComments()
        return try {
            val first = PdfObjectParser(input).parseIndirectObject(lexer.position) { null }.value
            first is PdfDictionary && first.containsKey("Linearized")
        } catch (_: MalformedFileException) {
            false
        }
    }

    private fun trailingData(lastMarker: Long?): FileSpan? {
        if (lastMarker == null) {
            return null
        }
        val end = lastMarker + endOfFileMarker.size
        var position = end
        while (position < input.size && PdfSyntax.isWhiteSpace(input.byteAt(position))) {
            position++
        }
        return if (position < input.size) FileSpan(end, input.size) else null
    }

    // endregion Methods
}
