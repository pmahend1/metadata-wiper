package com.prateekmahendrakar.metadatawiper.metadata.pdf

import com.prateekmahendrakar.metadatawiper.metadata.MalformedFileException
import com.prateekmahendrakar.metadatawiper.metadata.UnsupportedFileException
import com.prateekmahendrakar.metadatawiper.metadata.UnsupportedReason
import com.prateekmahendrakar.metadatawiper.metadata.io.ByteArrayChannel
import com.prateekmahendrakar.metadatawiper.metadata.io.FileSpan
import com.prateekmahendrakar.metadatawiper.metadata.pdf.PdfTestBytes.latin1
import org.apache.pdfbox.Loader
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertThrows
import org.junit.Assert.assertTrue
import org.junit.Test

class PdfDocumentReaderTest {

    // region State

    private val trailer = "/Root ${PdfSamples.CATALOG} 0 R /Info 20 0 R"

    // endregion State

    // region Methods

    @Test
    fun readsEveryCrossReferenceLayout() {
        for (layout in listOf(PdfTestLayout.Table, PdfTestLayout.Stream, PdfTestLayout.ObjectStreams, PdfTestLayout.Hybrid)) {
            val bytes = sample("Alice").build(trailer, layout)
            val document = read(bytes)
            assertEquals("$layout", "Alice", author(document))
            assertEquals("$layout", 1, document.revisionCount)
            assertFalse("$layout", document.reconstructed)
            assertEquals("$layout", 2, PdfMetadataReader(document).read().pageCount)

            // The builder's output must be a PDF an independent parser agrees with.
            Loader.loadPDF(bytes).use {
                assertEquals("$layout", 2, it.numberOfPages)
                assertEquals("$layout", "Alice", it.documentInformation.author)
            }
        }
    }

    @Test
    fun theNewestRevisionWinsAndEarlierOnesAreCounted() {
        for (layout in listOf(PdfTestLayout.Table, PdfTestLayout.Stream)) {
            val original = sample("Alice").build(trailer, layout)
            val update = PdfBuilder(base = original)
            update.set(20, "<< /Author (Bob) >>")
            val updated = update.build(trailer, layout)

            val document = read(updated)
            assertEquals("$layout", "Bob", author(document))
            assertEquals("$layout", 2, document.revisionCount)
            Loader.loadPDF(updated).use { assertEquals("$layout", "Bob", it.documentInformation.author) }
        }
    }

    @Test
    fun aFreeEntryInAnUpdateHidesTheOlderObject() {
        val original = sample("Alice").build(trailer)
        val text = String(original, Charsets.ISO_8859_1)
        val previous = text.substring(text.lastIndexOf("startxref") + 9).trim().lineSequence().first()
        // An update whose only entry frees object 20, the Info dictionary.
        val update = "xref\n20 1\n0000000000 00001 f \ntrailer\n<< /Size 21 /Root 1 0 R /Prev $previous >>\n" +
                     "startxref\n${original.size}\n%%EOF\n"
        val document = read(original + latin1(update))
        assertNull(document.dictionary(PdfReference(20, 0)))
        assertEquals(2, document.revisionCount)
    }

    @Test
    fun reconstructsAFileWithoutCrossReference() {
        val document = read(sample("Alice").build(trailer, PdfTestLayout.None))
        assertTrue(document.reconstructed)
        assertEquals("Alice", author(document))
        assertEquals(2, PdfMetadataReader(document).read().pageCount)
    }

    @Test
    fun reconstructsCompressedObjectsWhenTheXrefIsGone() {
        val bytes = sample("Alice").build(trailer, PdfTestLayout.ObjectStreams)
        val broken = withStartXref(bytes, 5)
        val document = read(broken)
        assertTrue(document.reconstructed)
        assertEquals("Alice", author(document))
    }

    @Test
    fun repairsObjectsTheXrefPointsPast() {
        val document = read(sample("Alice").build(trailer, wrongOffsets = setOf(20)))
        assertEquals("Alice", author(document))
        assertTrue(document.reconstructed)
    }

    // Offsets count from the start of the file, but some writers count from `%PDF-` after leading junk.
    @Test
    fun readsOffsetsRelativeToTheHeader() {
        val document = read(latin1("junk before the header\n") + sample("Alice").build(trailer))
        assertEquals("Alice", author(document))
        assertEquals(23L, document.headerOffset)
    }

    @Test
    fun reconstructsWhenThePrevChainLoops() {
        val bytes = sample("Alice").build(trailer)
        val text = String(bytes, Charsets.ISO_8859_1)
        val startXref = text.substring(text.lastIndexOf("startxref") + 9).trim().lineSequence().first()
        val looped = text.replace("/Size", "/Prev $startXref /Size")
        val document = read(latin1(looped))
        assertTrue(document.reconstructed)
        assertEquals("Alice", author(document))
    }

    @Test
    fun reconstructsWhenTheCrossReferenceIsOutOfRange() {
        val table = String(sample("Alice").build(trailer), Charsets.ISO_8859_1)
        val stream = String(sample("Alice").build(trailer, PdfTestLayout.Stream), Charsets.ISO_8859_1)
        val cases = mapOf("/Prev outside the file" to table.replace("/Size", "/Prev 99999999 /Size"),
                          "/W too wide" to stream.replace("/W [1 4 2]", "/W [1 9 2]"),
                          "/Index negative" to stream.replace("/Index [", "/Index [-5 1 "))
        for ([name, text] in cases) {
            assertTrue(name, text != table && text != stream)
            val document = read(latin1(text))
            assertTrue(name, document.reconstructed)
            assertEquals(name, "Alice", author(document))
        }
    }

    @Test
    fun reconstructsWhenTheCrossReferenceIsDamaged() {
        val table = String(sample("Alice").build(trailer), Charsets.ISO_8859_1)
        val stream = String(sample("Alice").build(trailer, PdfTestLayout.Stream), Charsets.ISO_8859_1)
        val catalogOffset = stream.indexOf("\n${PdfSamples.CATALOG} 0 obj") + 1L
        val cases = mapOf("/Prev not an integer" to table.replace("/Size", "/Prev 1.5 /Size"),
                          "/Prev negative" to table.replace("/Size", "/Prev -5 /Size"),
                          "subsection start not a number" to table.replace("xref\n0 1", "xref\nx 1"),
                          "subsection count not a number" to table.replace("xref\n0 1", "xref\n0 x"),
                          "subsection past the object limit" to table.replace("xref\n0 1", "xref\n7999999 2"),
                          "entry offset not a number" to table.replace("0000000000 65535 f", "x 65535 f"),
                          "entry generation too large" to table.replace("0000000000 65535 f", "0000000000 65536 f"),
                          "no /W" to stream.replace("/W [1 4 2]", "/V [1 4 2]"),
                          "/W of two widths" to stream.replace("/W [1 4 2]", "/W [1 4]"),
                          "/W negative" to stream.replace("/W [1 4 2]", "/W [-1 4 2]"),
                          "/W not integers" to stream.replace("/W [1 4 2]", "/W [1 4 /two]"),
                          "/Size not a number" to stream.replace("/Size", "/Size /x /OldSize"),
                          "/Size negative" to stream.replace("/Size", "/Size -1 /OldSize"),
                          "/Index count negative" to stream.replace("/Index [", "/Index [0 -1 "),
                          "/Index past the object limit" to stream.replace("/Index [", "/Index [7999999 2 "),
                          "startxref at an object that isn't a stream" to String(withStartXref(latin1(stream), catalogOffset), Charsets.ISO_8859_1))
        for ([name, text] in cases) {
            assertTrue(name, text != table && text != stream)
            val document = read(latin1(text))
            assertTrue(name, document.reconstructed)
            assertEquals(name, "Alice", author(document))
        }
        // Both are the only trailer, so nothing names the catalog.
        assertThrows(MalformedFileException::class.java) { read(latin1(stream.replace("/Type /XRef", "/Type /XRefs"))) }
        assertThrows(MalformedFileException::class.java) { read(latin1(table.replace("trailer\n", "trailer\n(text) "))) }
    }

    // Each appended section is empty and points back at the one before.
    @Test
    fun reconstructsWhenThePrevChainIsTooLong() {
        val original = String(sample("Alice").build(trailer), Charsets.ISO_8859_1)
        val text = StringBuilder(original.substring(0, original.lastIndexOf("startxref")))
        var previous = original.substring(original.lastIndexOf("startxref") + 9).trim().lineSequence().first().toLong()
        repeat(PdfLimits.MAX_XREF_SECTIONS) {
            val offset = text.length.toLong()
            text.append("xref\ntrailer\n<< /Prev $previous >>\n")
            previous = offset
        }
        text.append("startxref\n$previous\n%%EOF\n")
        val document = read(latin1(text.toString()))
        assertTrue(document.reconstructed)
        assertEquals("Alice", author(document))
    }

    @Test
    fun rejectsAFileWithoutACatalog() {
        val builder = PdfBuilder()
        builder.set(1, "<< /Type /Font >>")
        assertThrows(MalformedFileException::class.java) { read(builder.build("/Root 1 0 R")) }
        assertThrows(MalformedFileException::class.java) { read(builder.build("", PdfTestLayout.None)) }
        assertThrows(MalformedFileException::class.java) { read(latin1("not a PDF at all")) }
    }

    @Test
    fun refusesEncryptedFiles() {
        val builder = sample("Alice")
        builder.set(30, "<< /Filter /Standard /V 5 /R 6 >>")
        for (layout in listOf(PdfTestLayout.Table, PdfTestLayout.None)) {
            val exception = assertThrows(UnsupportedFileException::class.java) { read(builder.build("$trailer /Encrypt 30 0 R", layout)) }
            assertEquals(UnsupportedReason.Encrypted, exception.reason)
        }
    }

    @Test
    fun refusesObjectStreamsWithOtherFilters() {
        val bytes = String(sample("Alice").build(trailer, PdfTestLayout.ObjectStreams), Charsets.ISO_8859_1)
        val lzw = bytes.replace(Regex("(/Type /ObjStm /N \\d+ /First \\d+) /Filter /FlateDecode"), "$1 /Filter /LZWDecode")
        val exception = assertThrows(UnsupportedFileException::class.java) { PdfHandler().inspect(ByteArrayChannel(latin1(lzw))) }
        assertEquals(UnsupportedReason.NotYetSupported, exception.reason)
    }

    @Test
    fun readsIndirectAndWrongStreamLengths() {
        val builder = PdfSamples.document(pageCount = 1)
        builder.set(21, "9")
        builder.addStream("", latin1("BT ET"), length = "21 0 R", number = PdfSamples.pageNumber(1) + 1)
        val indirect = read(builder.build("/Root ${PdfSamples.CATALOG} 0 R"))
        assertEquals(5L, (indirect.resolve(PdfReference(PdfSamples.pageNumber(1) + 1, 0)) as PdfStream).data.length)

        builder.addStream("", latin1("BT ET"), length = "4000", number = PdfSamples.pageNumber(1) + 1)
        val wrong = read(builder.build("/Root ${PdfSamples.CATALOG} 0 R"))
        assertEquals(5L, (wrong.resolve(PdfReference(PdfSamples.pageNumber(1) + 1, 0)) as PdfStream).data.length)
    }

    @Test
    fun reconstructsStreamsWithIndirectLengths() {
        val content = PdfSamples.pageNumber(1) + 1
        val lengths = mapOf("found" to "21 0 R", "missing" to "30 0 R", "damaged" to "22 0 R")
        for ([name, length] in lengths) {
            val builder = PdfSamples.document(pageCount = 1)
            builder.set(21, "5")
            builder.set(22, "[1 2")
            builder.addStream("", latin1("BT ET"), length = length, number = content)
            val document = read(builder.build("/Root ${PdfSamples.CATALOG} 0 R", PdfTestLayout.None))
            assertTrue(name, document.reconstructed)
            assertEquals(name, 5L, (document.resolve(PdfReference(content, 0)) as PdfStream).data.length)
            assertTrue(name, document.dictionary(PdfReference(content, 0))?.containsKey("Length") == true)
        }
    }

    @Test
    fun skipsObjectNumbersTooLargeToBeObjectsWhenReconstructing() {
        val builder = sample("Alice")
        builder.addStream("", latin1("9999999999 0 obj"), number = 25)
        val document = read(builder.build(trailer, PdfTestLayout.None))
        assertTrue(document.reconstructed)
        assertEquals("Alice", author(document))
    }

    @Test
    fun findsDataAfterTheLastEndOfFile() {
        val bytes = sample("Alice").build(trailer)
        assertNull(read(bytes + latin1("\r\n  \n")).trailingData)
        val withTrailer = bytes + latin1("extra")
        assertEquals(FileSpan(bytes.size - 1L, withTrailer.size.toLong()), read(withTrailer).trailingData)
    }

    // An attached PDF stored uncompressed has its own `%%EOF`, which isn't a version of this one.
    @Test
    fun ignoresEndOfFileMarkersInsideStreams() {
        val builder = sample("Alice")
        builder.addStream("/Type /EmbeddedFile", latin1("%PDF-1.4\n1 0 obj << >> endobj\n%%EOF\n"), number = 25)
        builder.set(26, "<< /Type /Filespec /F (inner.pdf) /EF << /F 25 0 R >> >>")
        assertEquals(1, read(builder.build(trailer)).revisionCount)
    }

    private fun sample(author: String): PdfBuilder {
        val builder = PdfSamples.document()
        builder.set(20, "<< /Author ($author) /Producer (Fixture Writer) >>")
        return builder
    }

    private fun read(bytes: ByteArray): PdfDocument = PdfDocumentReader(ByteArrayChannel(bytes)).read()

    private fun author(document: PdfDocument): String? {
        val info = document.dictionary(document.trailer["Info"]) ?: return null
        return (info["Author"] as? PdfString)?.let { PdfText.decode(it.bytes) }
    }

    private fun withStartXref(bytes: ByteArray,
                              offset: Long): ByteArray {
        val text = String(bytes, Charsets.ISO_8859_1)
        val keyword = text.lastIndexOf("startxref")
        return latin1(text.substring(0, keyword) + "startxref\n$offset\n%%EOF\n")
    }

    // endregion Methods
}
