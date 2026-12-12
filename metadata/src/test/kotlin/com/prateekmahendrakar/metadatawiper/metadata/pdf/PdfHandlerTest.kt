package com.prateekmahendrakar.metadatawiper.metadata.pdf

import com.prateekmahendrakar.metadatawiper.metadata.HandlerHarness
import com.prateekmahendrakar.metadatawiper.metadata.MalformedFileException
import com.prateekmahendrakar.metadatawiper.metadata.MetadataCategory
import com.prateekmahendrakar.metadatawiper.metadata.MetadataLabel
import com.prateekmahendrakar.metadatawiper.metadata.MetadataWarning
import com.prateekmahendrakar.metadatawiper.metadata.MetadataWarningKind
import com.prateekmahendrakar.metadatawiper.metadata.StripOptions
import com.prateekmahendrakar.metadatawiper.metadata.UnsupportedFileException
import com.prateekmahendrakar.metadatawiper.metadata.UnsupportedReason
import com.prateekmahendrakar.metadatawiper.metadata.io.ByteArrayChannel
import com.prateekmahendrakar.metadatawiper.metadata.jpeg.JpegSegmentKind
import com.prateekmahendrakar.metadatawiper.metadata.jpeg.JpegTestData
import com.prateekmahendrakar.metadatawiper.metadata.pdf.PdfTestBytes.contains
import com.prateekmahendrakar.metadatawiper.metadata.pdf.PdfTestBytes.latin1
import com.prateekmahendrakar.metadatawiper.metadata.pdf.PdfTestBytes.withInflatedStreams
import org.apache.pdfbox.Loader
import org.apache.pdfbox.cos.COSName
import org.apache.pdfbox.pdmodel.PDDocument
import org.apache.pdfbox.text.PDFTextStripper
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertThrows
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.ByteArrayOutputStream
import java.security.MessageDigest
import kotlin.random.Random

// The plans' §5 contract for PDFs: metadata gone everywhere, content streams unchanged, PDFBox agrees, and cleaning twice changes nothing.
class PdfHandlerTest {

    // region State

    private val handler = PdfHandler()
    private val harness = HandlerHarness(handler)
    private val root = "/Root ${PdfSamples.CATALOG} 0 R"
    private val fixtures = listOf("pdf-info-revised.pdf", "pdf-objstm.pdf", "pdf-linearized.pdf")

    private val imageEntries = "/Type /XObject /Subtype /Image /Width 8 /Height 8 /ColorSpace /DeviceRGB /BitsPerComponent 8"

    private val xmp = """
        <?xpacket begin="" id="W5M0MpCehiHzreSzNTczkc9d"?>
        <x:xmpmeta xmlns:x="adobe:ns:meta/"><rdf:RDF xmlns:rdf="http://www.w3.org/1999/02/22-rdf-syntax-ns#">
        <rdf:Description rdf:about="" xmlns:dc="http://purl.org/dc/elements/1.1/" xmlns:xmp="http://ns.adobe.com/xap/1.0/"
            xmlns:pdfaid="http://www.aiim.org/pdfa/ns/id/" xmp:CreatorTool="Fixture Office" pdfaid:part="2" pdfaid:conformance="B">
          <dc:creator><rdf:Seq><rdf:li>Bob Example</rdf:li></rdf:Seq></dc:creator>
        </rdf:Description></rdf:RDF></x:xmpmeta>
        <?xpacket end="w"?>
    """.trimIndent()

    // endregion State

    // region Methods

    @Test
    fun fixturesMeetTheContract() {
        for (name in fixtures) {
            val original = harness.fixture(name)
            val [output, _] = harness.strip(original)
            assertCleanCopy(name, original, output)
        }
    }

    // The first revision still says Alice under Bob's update; only a full rewrite gets rid of her.
    @Test
    fun earlierRevisionsAreGone() {
        val original = harness.fixture("pdf-info-revised.pdf")
        val [output, report] = harness.strip(original)
        assertNoText("pdf-info-revised.pdf", output, "Alice", "Bob", "Fixture Writer", "Fixture PDF Library", "Fixture Report", "D:2026")
        assertEquals(MetadataLabel.EARLIER_VERSIONS, report.removed.first().label)
        harness.assertHas(report.removed, MetadataCategory.People, MetadataLabel.AUTHOR, "Bob")
        assertEquals(1, handler.inspectDocument(ByteArrayChannel(output)).revisionCount)
    }

    @Test
    fun everyLayoutMeetsTheContract() {
        for (layout in PdfTestLayout.entries) {
            val builder = PdfSamples.document(pageEntries = "/PieceInfo << /Illustrator << /Private 21 0 R >> >>")
            builder.set(20, "<< /Author (Alice Author) /Producer (Fixture Writer) >>")
            builder.set(21, "<< /AIPrivateData1 (Alice artwork) >>")
            val original = builder.build("$root /Info 20 0 R /ID [<0A1B2C> <0A1B2C>]", layout)
            val [output, _] = harness.strip(original)
            assertCleanCopy(layout.name, original, output)
            assertNoText(layout.name, output, "Alice", "Fixture", "0A1B2C")
        }
    }

    // Object streams in, object streams out; a plain file stays plain, with a classic table.
    @Test
    fun keepsTheKindOfCrossReference() {
        val plain = harness.strip(PdfSamples.document().build(root, PdfTestLayout.Table)).first
        assertTrue(contains(plain, "\nxref\n0 "))
        assertFalse(contains(plain, "/ObjStm"))

        val compressed = harness.strip(PdfSamples.document(version = "1.4").build(root, PdfTestLayout.ObjectStreams)).first
        assertTrue(contains(compressed, "/Type /ObjStm"))
        assertTrue(contains(compressed, "/Type /XRef"))
        assertTrue(String(compressed, Charsets.ISO_8859_1).startsWith("%PDF-1.5\n"))
    }

    @Test
    fun splitsManyObjectsOverSeveralObjectStreams() {
        val output = harness.strip(PdfSamples.document(pageCount = 120).build(root, PdfTestLayout.ObjectStreams)).first
        assertEquals(2, Regex("/Type /ObjStm").findAll(String(output, Charsets.ISO_8859_1)).count())
        Loader.loadPDF(output).use { assertEquals(120, it.numberOfPages) }
    }

    // Numbers count up from the catalog, so gaps can't hint at what was taken out.
    @Test
    fun renumbersObjectsFromOne() {
        val builder = PdfSamples.document()
        builder.set(40, "<< /Author (Alice) >>")
        val [output, _] = harness.strip(builder.build("$root /Info 40 0 R"))
        val numbers = Regex("(?m)^(\\d+) 0 obj").findAll(String(output, Charsets.ISO_8859_1)).map { it.groupValues[1].toInt() }.toList()
        assertEquals((1..numbers.size).toList(), numbers)
        assertTrue(contains(output, "trailer\n<< /Size ${numbers.size + 1} /Root 1 0 R /ID ["))
    }

    // The /ID is the MD5 of the body: it carries nothing over, and the reader doesn't list it.
    @Test
    fun setsTheDocumentIdFromTheContent() {
        val [output, _] = harness.strip(PdfSamples.document().build("$root /ID [<0A1B2C> <0D1E2F>]"))
        val text = String(output, Charsets.ISO_8859_1)
        val body = output.copyOf(text.lastIndexOf("\nxref\n") + 1)
        val md5 = MessageDigest.getInstance("MD5").digest(body).joinToString("") { "%02X".format(it.toInt() and 0xFF) }
        assertTrue(text.contains("/ID [<$md5> <$md5>]"))
        assertFalse(harness.inspect(output).items.any { it.label == MetadataLabel.DOCUMENT_ID })
    }

    // A comment's text is content; its author and dates aren't. A widget's /T names its form field.
    @Test
    fun removesCommentAuthorsButKeepsCommentTextAndFieldNames() {
        val builder = PdfSamples.document(pageEntries = "/Annots [20 0 R 21 0 R]",
                                          catalogEntries = "/AcroForm << /Fields [21 0 R] >>")
        builder.set(20, "<< /Type /Annot /Subtype /Text /Rect [0 0 10 10] /T (Alice Reviewer) /M (D:20260912) " +
                        "/NM (uuid-1234) /CreationDate (D:20260911) /Contents (Fix this) >>")
        builder.set(21, "<< /Type /Annot /Subtype /Widget /FT /Tx /Rect [0 0 10 10] /T (customer_name) /V (Acme) >>")
        val original = builder.build(root)
        val [output, report] = harness.strip(original)
        assertCleanCopy("annotations", original, output)
        assertNoText("annotations", output, "Alice", "D:2026091", "uuid-1234")
        assertTrue(contains(output, "(Fix this)"))
        assertTrue(contains(output, "(customer_name)"))
        assertTrue(contains(output, "(Acme)"))
        harness.assertHas(report.removed, MetadataCategory.People, MetadataLabel.COMMENT_AUTHOR, "Alice Reviewer")
    }

    // Decision 4: attachments are content, so they stay, byte for byte. Only their dates go.
    @Test
    fun keepsAttachmentsAndRemovesTheirDates() {
        val builder = PdfSamples.document(catalogEntries = "/Names << /EmbeddedFiles << /Names [(notes.txt) 21 0 R] >> >> /AF [21 0 R]",
                                          pageEntries = "/Annots [23 0 R]")
        builder.addStream("/Type /EmbeddedFile /Params << /Size 11 /CreationDate (D:20260901080000Z) /ModDate (D:20260902) >>",
                          latin1("secret note"),
                          number = 20)
        builder.set(21, "<< /Type /Filespec /F (notes.txt) /EF << /F 20 0 R >> /AFRelationship /Data >>")
        builder.addStream("/Type /EmbeddedFile", latin1("a,b\n1,2\n"), number = 22)
        builder.set(23, "<< /Type /Annot /Subtype /FileAttachment /Rect [0 0 10 10] /T (Alice) /M (D:20260903) " +
                        "/FS << /Type /Filespec /F (data.csv) /EF << /F 22 0 R >> >> >>")
        val original = builder.build(root)
        val [output, report] = harness.strip(original)
        assertCleanCopy("attachments", original, output)
        assertNoText("attachments", output, "Alice", "D:2026090")
        assertTrue(contains(output, "secret note"))
        assertTrue(contains(output, "a,b\n1,2\n"))
        assertEquals(listOf("notes.txt", "data.csv"), report.kept.filter { it.label == MetadataLabel.ATTACHED_FILE }.map { it.detail })
        assertTrue(report.removed.none { it.category == MetadataCategory.Attachment })
        assertEquals(listOf(MetadataWarning(MetadataWarningKind.AttachmentsKept)), report.warnings)
        Loader.loadPDF(output).use {
            assertEquals(setOf("notes.txt"), it.documentCatalog.names.embeddedFiles.names.keys)
        }
    }

    @Test
    fun removesThumbnailsPrivateDataAndModificationDates() {
        val builder = PdfSamples.document(pageEntries = "/Thumb 20 0 R /PieceInfo << /Illustrator << /Private 21 0 R >> >> " +
                                                        "/LastModified (D:20260914120000Z) /Metadata 22 0 R")
        builder.addStream("/Width 1 /Height 1 /ColorSpace /DeviceGray /BitsPerComponent 8", latin1("T"), number = 20)
        builder.set(21, "<< /AIPrivateData1 (Alice artwork) >>")
        builder.addStream("/Type /Metadata /Subtype /XML", latin1(xmp), number = 22)
        val original = builder.build(root)
        val [output, _] = harness.strip(original)
        assertCleanCopy("page metadata", original, output)
        assertNoText("page metadata", output, "Alice", "D:20260914", "Bob Example", "/Thumb", "/PieceInfo", "/Metadata")
    }

    // The camera fixture's EXIF holds GPS. In a PDF, its headers are cleaned and its scan data copied as it is.
    @Test
    fun cleansJpegImagesAndKeepsTheirScanData() {
        val jpeg = harness.fixture("jpeg-camera.jpg")
        val builder = PdfSamples.document(pageCount = 1, pageEntries = "/Resources << /XObject << /Im1 20 0 R >> >>")
        builder.addStream("$imageEntries /Filter /DCTDecode", jpeg, number = 20)
        val original = builder.build(root)
        val [output, report] = harness.strip(original)
        assertCleanCopy("jpeg", original, output)
        harness.assertHas(report.removed, MetadataCategory.Location, MetadataLabel.GPS, "48.858217, 2.294500")
        assertEquals(emptyList<MetadataWarning>(), report.warnings)

        val image = Loader.loadPDF(output).use {
            val xObject = it.getPage(0).resources.getXObject(COSName.getPDFName("Im1"))
            xObject.cosObject.createRawInputStream().use { stream -> stream.readAllBytes() }
        }
        assertEquals(-1, harness.indexOf(image, latin1("Exif\u0000\u0000")))
        assertEquals(scanData(jpeg), scanData(image))
    }

    // The color profile follows the user's setting, as it does for a JPEG on its own.
    @Test
    fun jpegColorProfilesFollowTheSetting() {
        val jpeg = harness.fixture("jpeg-icc.jpg")
        val builder = PdfSamples.document(pageCount = 1, pageEntries = "/Resources << /XObject << /Im1 20 0 R >> >>")
        builder.addStream("$imageEntries /Filter /DCTDecode", jpeg, number = 20)
        val original = builder.build(root)
        val kept = harness.strip(original, StripOptions(keepColorProfile = true)).first
        val removed = harness.strip(original, StripOptions(keepColorProfile = false)).first
        assertTrue(contains(kept, "ICC_PROFILE"))
        assertFalse(contains(removed, "ICC_PROFILE"))
    }

    // A JPEG cut short has no EOI, so only its headers can be cleaned; one that isn't a JPEG at all is copied as it is.
    @Test
    fun warnsAboutJpegsItCantCleanInFull() {
        val jpeg = harness.fixture("jpeg-camera.jpg")
        val truncated = jpeg.copyOf(jpeg.size - 100)
        val builder = PdfSamples.document(pageCount = 1, pageEntries = "/Resources << /XObject << /Im1 20 0 R /Im2 21 0 R >> >>")
        builder.addStream("$imageEntries /Filter /DCTDecode", truncated, number = 20)
        builder.addStream("$imageEntries /Filter [/DCTDecode]", latin1("not a JPEG"), number = 21)
        val original = builder.build(root)
        val [output, report] = harness.strip(original)
        assertCleanCopy("damaged jpeg", original, output)
        assertEquals(listOf(MetadataWarning(MetadataWarningKind.ImageMetadataNotChecked, listOf("2"))), report.warnings)
        assertTrue(contains(output, "not a JPEG"))
        assertEquals(-1, harness.indexOf(output, latin1("Exif\u0000\u0000")))
    }

    // A JP2 file has boxes that can hold XMP; a bare codestream and a plain Flate image have nowhere to keep any.
    @Test
    fun warnsAboutImagesItDoesntCheck() {
        val jp2 = byteArrayOf(0, 0, 0, 0x0C, 0x6A, 0x50, 0x20, 0x20, 0x0D, 0x0A, 0x87.toByte(), 0x0A) + latin1("rest of the file")
        val codestream = byteArrayOf(0xFF.toByte(), 0x4F, 0xFF.toByte(), 0x51) + latin1("codestream")
        val resources = "/Resources << /XObject << /A 20 0 R /B 21 0 R /C 22 0 R /D 23 0 R >> >>"
        val builder = PdfSamples.document(pageCount = 1, pageEntries = resources)
        builder.addStream("$imageEntries /Filter /JPXDecode", jp2, number = 20)
        builder.addStream("$imageEntries /Filter /JPXDecode", codestream, number = 21)
        builder.addStream("$imageEntries /Filter [/FlateDecode /DCTDecode]", latin1("chain"), number = 22)
        builder.addStream("$imageEntries /Filter /FlateDecode", PdfTestBytes.deflate(ByteArray(192)), number = 23)
        val [output, report] = harness.strip(builder.build(root))
        assertEquals(listOf(MetadataWarning(MetadataWarningKind.ImageMetadataNotChecked, listOf("2"))), report.warnings)
        assertTrue(contains(output, "rest of the file"))
    }

    // A filter array can name its filters through references, and JPX data too short for the signature has no boxes.
    @Test
    fun readsFilterArraysThroughReferences() {
        val jp2 = byteArrayOf(0, 0, 0, 0x0C, 0x6A, 0x50, 0x20, 0x20, 0x0D, 0x0A, 0x87.toByte(), 0x0A) + latin1("rest of the file")
        val builder = PdfSamples.document(pageCount = 1, pageEntries = "/Resources << /XObject << /A 20 0 R /B 21 0 R >> >>")
        builder.addStream("$imageEntries /Filter [30 0 R 5]", jp2, number = 20)
        builder.addStream("$imageEntries /Filter /JPXDecode", byteArrayOf(0, 0, 0, 0x0C), number = 21)
        builder.set(30, "/JPXDecode")
        val report = harness.strip(builder.build(root)).second
        assertEquals(listOf(MetadataWarning(MetadataWarningKind.ImageMetadataNotChecked, listOf("1"))), report.warnings)
    }

    // References to object 0, past the last object or to one with no entry are written as null; the kept one is renumbered after the page tree.
    @Test
    fun writesReferencesToObjectsThatArentThereAsNull() {
        val builder = PdfSamples.document(catalogEntries = "/Extra [0 0 R 999 0 R 15 0 R 20 0 R]")
        builder.set(20, "(kept)")
        val output = harness.strip(builder.build(root)).first
        assertTrue(contains(output, "/Extra [null null null 3 0 R]"))
    }

    @Test
    fun numbersMoreObjectsThanItFirstMakesRoomFor() {
        val builder = PdfSamples.document(catalogEntries = "/Extra [${(100 until 1200).joinToString(" ") { "$it 0 R" }}]")
        for (number in 100 until 1200) {
            builder.set(number, "$number")
        }
        val output = harness.strip(builder.build(root)).first
        assertTrue(PdfDocumentReader(ByteArrayChannel(output)).read().resolver.objectNumbers.size > 1100)
    }

    @Test
    fun rejectsACatalogThatIsntAnIndirectObject() {
        val bytes = PdfSamples.document().build("/Root << /Type /Catalog /Pages ${PdfSamples.PAGES} 0 R >>")
        assertThrows(MalformedFileException::class.java) { harness.strip(bytes) }
    }

    // Removing the XMP would void a PDF/A claim, so the claim alone is written back.
    @Test
    fun keepsOnlyThePdfaClaim() {
        val builder = PdfSamples.document(catalogEntries = "/Metadata 20 0 R /OutputIntents [21 0 R]")
        builder.addStream("/Type /Metadata /Subtype /XML", latin1(xmp), number = 20)
        builder.set(21, "<< /Type /OutputIntent /S /GTS_PDFA1 /OutputConditionIdentifier (sRGB) >>")
        val original = builder.build(root)
        val [output, _] = harness.strip(original)
        assertNoText("pdf/a", output, "Bob Example", "Fixture Office")
        assertTrue(contains(output, "<pdfaid:part>2</pdfaid:part>"))
        assertTrue(contains(output, "<pdfaid:conformance>B</pdfaid:conformance>"))
        assertTrue(contains(output, "/GTS_PDFA1"))
        harness.assertOnlyKeptCategoriesRemain("pdf/a", output)
        assertEquals(output.toList(), harness.strip(output).first.toList())
        Loader.loadPDF(output).use { assertTrue(it.documentCatalog.metadata != null) }
    }

    @Test
    fun warnsThatAnXfaFormWasKept() {
        val builder = PdfSamples.document(catalogEntries = "/AcroForm << /Fields [] /XFA 20 0 R >>")
        builder.addStream("", latin1("<xdp:xdp/>"), number = 20)
        val [output, report] = harness.strip(builder.build(root))
        assertEquals(listOf(MetadataWarning(MetadataWarningKind.XfaFormKept)), report.warnings)
        assertTrue(contains(output, "<xdp:xdp/>"))
    }

    // Usage rights are an Adobe signature over the file, which the rewrite would break anyway.
    @Test
    fun dropsUsageRights() {
        val builder = PdfSamples.document(catalogEntries = "/Perms << /UR3 20 0 R >>")
        builder.set(20, "<< /Type /Sig /Name (Usage Rights Server) /ByteRange [0 1 2 3] /Contents <00> >>")
        val [output, _] = harness.strip(builder.build(root))
        assertNoText("perms", output, "Usage Rights Server", "/Perms")
    }

    @Test
    fun refusesSignedAndEncryptedFilesWithoutWriting() {
        val builder = PdfSamples.document(catalogEntries = "/AcroForm << /Fields [20 0 R] /SigFlags 3 >>")
        builder.set(20, "<< /FT /Sig /T (Signature1) /V 21 0 R >>")
        builder.set(21, "<< /Type /Sig /Name (Alice Signer) /ByteRange [0 1 2 3] /Contents <00> >>")
        val refused = mapOf(builder.build(root) to UnsupportedReason.Signed,
                            harness.fixture("pdf-encrypted.pdf") to UnsupportedReason.Encrypted,
                            harness.fixture("pdf-owner-only.pdf") to UnsupportedReason.Encrypted)
        for ([bytes, reason] in refused) {
            val output = ByteArrayOutputStream()
            val exception = assertThrows(UnsupportedFileException::class.java) {
                handler.strip(ByteArrayChannel(bytes), output, StripOptions())
            }
            assertEquals(reason, exception.reason)
            assertEquals(0, output.size())
        }
    }

    // Readers take the data up to `endstream` when /Length is wrong, and so does the rewrite.
    @Test
    fun copiesStreamsWithIndirectAndWrongLengths() {
        val builder = PdfSamples.document(pageCount = 1)
        val content = latin1("BT /F1 24 Tf 72 720 Td (Hello) Tj ET")
        builder.addStream("", content, length = "30 0 R", number = PdfSamples.pageNumber(1) + 1)
        builder.set(30, content.size.toString())
        val indirect = builder.build(root)
        builder.addStream("", content, length = "7", number = PdfSamples.pageNumber(1) + 1)
        val wrong = builder.build(root)
        // PDFBox takes the line end before `endstream` as data when /Length is wrong, so it can't be the reference there.
        for ([name, original] in listOf("indirect" to indirect, "wrong" to wrong)) {
            val [output, _] = harness.strip(original)
            assertCleanCopy(name, original, output, compareContentStreams = name == "indirect")
            assertTrue(contains(output, "/Length ${content.size} >>\nstream\nBT /F1 24 Tf 72 720 Td (Hello) Tj ET\nendstream"))
        }
    }

    // A reference to an object the file doesn't have means null, and is written as one.
    @Test
    fun writesMissingObjectsAsNull() {
        val [output, _] = harness.strip(PdfSamples.document(catalogEntries = "/OpenAction 99 0 R").build(root))
        assertTrue(contains(output, "/OpenAction null"))
    }

    @Test
    fun dropsDataAfterTheEnd() {
        val original = PdfSamples.document().build(root) + latin1("appended by Alice")
        val [output, report] = harness.strip(original)
        assertNoText("trailing", output, "Alice")
        harness.assertHas(report.removed, MetadataCategory.EmbeddedMedia, MetadataLabel.END_OF_FILE_DATA)
    }

    // Cuts and damaged bytes end in a result or one of the two expected exceptions, never another one or a hang.
    @Test
    fun survivesTruncationAndCorruption() {
        val random = Random(7)
        val samples = fixtures.map { harness.fixture(it) } +
                      PdfSamples.document().build(root, PdfTestLayout.ObjectStreams)
        val started = System.nanoTime()
        for (bytes in samples) {
            repeat(100) {
                stripDamaged(bytes.copyOf(random.nextInt(bytes.size)))
                val corrupted = bytes.copyOf()
                repeat(4) { corrupted[random.nextInt(corrupted.size)] = random.nextInt(256).toByte() }
                stripDamaged(corrupted)
            }
        }
        assertTrue(System.nanoTime() - started < 60_000_000_000L)
    }

    /*
     * A 1 GB image stream that only exists as a channel. Copying must stream it: holding it
     * would need more heap than the test JVM has. Its bytes are zeros, so the output is checked
     * by size and by the surrounding parts.
     */
    @Test
    fun cleansALargeFileWithBoundedMemory() {
        val streamSize = 1L shl 30
        val prefix = latin1("%PDF-1.7\n1 0 obj\n<< /Type /Catalog /Pages 2 0 R >>\nendobj\n" +
                            "2 0 obj\n<< /Type /Pages /Kids [3 0 R] /Count 1 >>\nendobj\n" +
                            "3 0 obj\n<< /Type /Page /Parent 2 0 R /MediaBox [0 0 612 792] /Resources << /XObject << /Im1 4 0 R >> >> >>\nendobj\n" +
                            "4 0 obj\n<< /Type /XObject /Subtype /Image /Width 32768 /Height 32768 /ColorSpace /DeviceGray " +
                            "/BitsPerComponent 8 /Length $streamSize >>\nstream\n")
        val suffix = latin1("\nendstream\nendobj\n5 0 obj\n<< /Author (Alice) >>\nendobj\ntrailer\n<< /Size 6 /Root 1 0 R /Info 5 0 R >>\n%%EOF\n")
        val output = CountingOutput()
        val report = handler.strip(ZeroFilledChannel(prefix, streamSize, suffix), output, StripOptions())
        harness.assertHas(report.removed, MetadataCategory.People, MetadataLabel.AUTHOR, "Alice")
        assertTrue(output.count > streamSize)
        assertTrue(output.count < streamSize + 2048)
    }

    private fun stripDamaged(bytes: ByteArray) {
        try {
            handler.strip(ByteArrayChannel(bytes), ByteArrayOutputStream(), StripOptions())
        } catch (_: MalformedFileException) {
        } catch (_: UnsupportedFileException) {
        }
    }

    /*
     * The §5 checks shared by every case: nothing removable left, the same pages, text and
     * content streams in PDFBox, no /Info and no catalog XMP, and the same bytes when cleaned
     * again.
     */
    private fun assertCleanCopy(name: String,
                                original: ByteArray,
                                output: ByteArray,
                                compareContentStreams: Boolean = true) {
        harness.assertOnlyKeptCategoriesRemain(name, output)
        assertEquals("$name isn't idempotent", output.toList(), harness.strip(output).first.toList())
        Loader.loadPDF(original).use { before ->
            Loader.loadPDF(output).use { after ->
                assertEquals(name, before.numberOfPages, after.numberOfPages)
                assertEquals(name, PDFTextStripper().getText(before), PDFTextStripper().getText(after))
                if (compareContentStreams) {
                    assertEquals(name, contentStreams(before), contentStreams(after))
                }
                assertNull(name, after.document.trailer.getDictionaryObject(COSName.INFO))
                assertNull(name, after.documentCatalog.metadata)
            }
        }
    }

    private fun contentStreams(document: PDDocument): List<List<Byte>> {
        return document.pages.flatMap { page ->
            page.contentStreams.asSequence().map { stream -> stream.cosObject.createRawInputStream().use { it.readAllBytes().toList() } }
                                            .toList()
        }
    }

    // Removed text must be gone from the file and from every stream in it, in the encodings PDFs use.
    private fun assertNoText(name: String,
                             output: ByteArray,
                             vararg texts: String) {
        val everything = withInflatedStreams(output)
        harness.assertNoText(name, everything, *texts)
        for (text in texts) {
            assertEquals("$name still holds \"$text\"", -1, harness.indexOf(everything, text.toByteArray(Charsets.UTF_16BE)))
        }
    }

    private fun scanData(jpeg: ByteArray): List<Byte> {
        val scan = JpegTestData.segments(jpeg).first { it.kind == JpegSegmentKind.Scan }
        return jpeg.copyOfRange(scan.start.toInt(), scan.end.toInt()).toList()
    }

    // endregion Methods
}

