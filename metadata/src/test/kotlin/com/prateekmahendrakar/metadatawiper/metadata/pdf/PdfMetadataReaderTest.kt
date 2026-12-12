package com.prateekmahendrakar.metadatawiper.metadata.pdf

import com.prateekmahendrakar.metadatawiper.metadata.HandlerHarness
import com.prateekmahendrakar.metadatawiper.metadata.MalformedFileException
import com.prateekmahendrakar.metadatawiper.metadata.MetadataCategory
import com.prateekmahendrakar.metadatawiper.metadata.MetadataItem
import com.prateekmahendrakar.metadatawiper.metadata.MetadataLabel
import com.prateekmahendrakar.metadatawiper.metadata.UnsupportedFileException
import com.prateekmahendrakar.metadatawiper.metadata.UnsupportedReason
import com.prateekmahendrakar.metadatawiper.metadata.io.ByteArrayChannel
import com.prateekmahendrakar.metadatawiper.metadata.pdf.PdfTestBytes.deflate
import com.prateekmahendrakar.metadatawiper.metadata.pdf.PdfTestBytes.latin1
import org.apache.pdfbox.Loader
import org.apache.pdfbox.cos.COSName
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertThrows
import org.junit.Assert.assertTrue
import org.junit.Test

class PdfMetadataReaderTest {

    // region State

    private val handler = PdfHandler()
    private val harness = HandlerHarness(handler)
    private val root = "/Root ${PdfSamples.CATALOG} 0 R"

    private val xmp = """
        <?xpacket begin="" id="W5M0MpCehiHzreSzNTczkc9d"?>
        <x:xmpmeta xmlns:x="adobe:ns:meta/"><rdf:RDF xmlns:rdf="http://www.w3.org/1999/02/22-rdf-syntax-ns#">
        <rdf:Description rdf:about="" xmlns:dc="http://purl.org/dc/elements/1.1/" xmlns:xmp="http://ns.adobe.com/xap/1.0/"
            xmlns:xmpMM="http://ns.adobe.com/xap/1.0/mm/" xmp:CreatorTool="Fixture Office" xmpMM:DocumentID="uuid:1234">
          <dc:creator><rdf:Seq><rdf:li>Bob Example</rdf:li></rdf:Seq></dc:creator>
          <xmpMM:History><rdf:Seq><rdf:li xmpMM:action="saved"/><rdf:li xmpMM:action="saved"/></rdf:Seq></xmpMM:History>
        </rdf:Description></rdf:RDF></x:xmpmeta>
        <?xpacket end="w"?>
    """.trimIndent()

    // endregion State

    // region Methods

    @Test
    fun listsTheInfoDictionary() {
        val builder = PdfSamples.document()
        builder.set(20, "<< /Author <FEFF005A006F00EB> /Creator (Fixture Office) /Producer (Fixture PDF Library) " +
                        "/Title (Quarterly) /CreationDate (D:20260912100000+02'00') /Company (Example Ltd) /Empty () >>")
        val items = inspect(builder.build("$root /Info 20 0 R"))
        assertEquals(listOf(MetadataItem(MetadataCategory.People, MetadataLabel.AUTHOR, "Zoë", 8),
                            MetadataItem(MetadataCategory.Software, MetadataLabel.CREATOR_TOOL, "Fixture Office", 14),
                            MetadataItem(MetadataCategory.Software, MetadataLabel.PRODUCER, "Fixture PDF Library", 19),
                            MetadataItem(MetadataCategory.Other, MetadataLabel.TITLE, "Quarterly", 9),
                            MetadataItem(MetadataCategory.DateTime, MetadataLabel.CREATION_TIME, "2026-09-12T10:00:00+02:00", 23),
                            MetadataItem(MetadataCategory.Other, "Company", "Example Ltd", 11)),
                     items)
    }

    @Test
    fun listsInfoNamesNumbersAndBooleans() {
        val builder = PdfSamples.document()
        builder.set(20, "<< /Department /Sales /Revision 3 /Reviewed true /Pages [1 2] >>")
        val items = inspect(builder.build("$root /Info 20 0 R"))
        assertEquals(listOf(MetadataItem(MetadataCategory.Other, "Department", "Sales", 0),
                            MetadataItem(MetadataCategory.Other, "Revision", "3", 0),
                            MetadataItem(MetadataCategory.Other, "Reviewed", "true", 0)),
                     items)
    }

    @Test
    fun listsXmpCoordinates() {
        val packet = """
            <x:xmpmeta xmlns:x="adobe:ns:meta/"><rdf:RDF xmlns:rdf="http://www.w3.org/1999/02/22-rdf-syntax-ns#">
            <rdf:Description rdf:about="" xmlns:exif="http://ns.adobe.com/exif/1.0/" exif:GPSLatitude="48,51.49N"/>
            </rdf:RDF></x:xmpmeta>
        """.trimIndent()
        val builder = PdfSamples.document(catalogEntries = "/Metadata 20 0 R")
        builder.addStream("/Type /Metadata /Subtype /XML", latin1(packet), number = 20)
        harness.assertHas(inspect(builder.build(root)), MetadataCategory.Location, MetadataLabel.GPS, "48,51.49N")
    }

    @Test
    fun countsXmpItCantDecodeOrIsTooLargeToRead() {
        val tooLarge = ByteArray(4 * 1024 * 1024 + 1) { ' '.code.toByte() }
        val streams = mapOf("damaged" to ("/Type /Metadata /Subtype /XML /Filter /FlateDecode" to latin1("not deflated")),
                            "unknown filter" to ("/Type /Metadata /Subtype /XML /Filter /JBIG2Decode" to latin1(xmp)),
                            "too large" to ("/Type /Metadata /Subtype /XML" to latin1(xmp) + tooLarge))
        for ([name, stream] in streams) {
            val builder = PdfSamples.document(catalogEntries = "/Metadata 20 0 R")
            builder.addStream(stream.first, stream.second, number = 20)
            val items = inspect(builder.build(root))
            assertEquals(name, listOf(MetadataLabel.XMP), items.map { it.label })
        }
    }

    @Test
    fun listsTheDocumentId() {
        val items = inspect(PdfSamples.document().build("$root /ID [<0A1B2C> <0A1B2C>]"))
        assertEquals(listOf(MetadataItem(MetadataCategory.Other, MetadataLabel.DOCUMENT_ID, "0a1b2c")), items)
    }

    @Test
    fun summarizesCatalogXmp() {
        val builder = PdfSamples.document(catalogEntries = "/Metadata 20 0 R")
        builder.addStream("/Type /Metadata /Subtype /XML", latin1(xmp), number = 20)
        val items = inspect(builder.build(root))
        harness.assertHas(items, MetadataCategory.Other, MetadataLabel.XMP, "1")
        harness.assertHas(items, MetadataCategory.People, MetadataLabel.AUTHOR, "Bob Example")
        harness.assertHas(items, MetadataCategory.Software, MetadataLabel.CREATOR_TOOL, "Fixture Office")
        harness.assertHas(items, MetadataCategory.Other, MetadataLabel.DOCUMENT_ID, "uuid:1234")
        harness.assertHas(items, MetadataCategory.Other, MetadataLabel.EDIT_HISTORY, "2")
    }

    @Test
    fun readsFlateCompressedXmpOnAnyObject() {
        val builder = PdfSamples.document(pageEntries = "/Metadata 20 0 R")
        builder.addStream("/Type /Metadata /Subtype /XML /Filter /FlateDecode", deflate(latin1(xmp)), number = 20)
        val items = inspect(builder.build(root))
        harness.assertHas(items, MetadataCategory.Other, MetadataLabel.XMP, "1")
        harness.assertHas(items, MetadataCategory.People, MetadataLabel.AUTHOR, "Bob Example")
    }

    // A widget's /T is its form field's name, which the form needs; only markup annotations have authors.
    @Test
    fun listsCommentAuthorsButNotFieldNames() {
        val builder = PdfSamples.document(pageEntries = "/Annots [20 0 R 21 0 R 22 0 R]")
        builder.set(20, "<< /Type /Annot /Subtype /Text /Rect [0 0 10 10] /T (Alice Reviewer) /M (D:20260912) /Contents (Fix this) >>")
        builder.set(21, "<< /Type /Annot /Subtype /Highlight /Rect [0 0 10 10] /T (Alice Reviewer) /CreationDate (D:20260913) >>")
        builder.set(22, "<< /Type /Annot /Subtype /Widget /FT /Tx /Rect [0 0 10 10] /T (customer_name) >>")
        val items = inspect(builder.build(root))
        assertEquals(listOf(MetadataItem(MetadataCategory.People, MetadataLabel.COMMENT_AUTHOR, "Alice Reviewer"),
                            MetadataItem(MetadataCategory.DateTime, MetadataLabel.COMMENT_DATES, "2")),
                     items)
    }

    @Test
    fun listsAttachmentsFromAnnotationsAndTheNameTree() {
        val builder = PdfSamples.document(catalogEntries = "/Names << /EmbeddedFiles << /Names [(notes.txt) 21 0 R] >> >>",
                                          pageEntries = "/Annots [23 0 R]")
        builder.addStream("/Type /EmbeddedFile /Params << /Size 11 >>", latin1("secret note"), number = 20)
        builder.set(21, "<< /Type /Filespec /F (notes.txt) /UF <FEFF006E006F007400650073002E007400780074> /EF << /F 20 0 R >> >>")
        builder.addStream("/Type /EmbeddedFile", latin1("a,b\n1,2\n"), number = 22)
        builder.set(23, "<< /Type /Annot /Subtype /FileAttachment /Rect [0 0 10 10] /FS << /Type /Filespec /F (data.csv) /EF << /F 22 0 R >> >> >>")
        val items = inspect(builder.build(root))
        harness.assertHas(items, MetadataCategory.Attachment, MetadataLabel.ATTACHED_FILE, "notes.txt")
        harness.assertHas(items, MetadataCategory.Attachment, MetadataLabel.ATTACHED_FILE, "data.csv")
        assertEquals(listOf(11L, 8L), items.filter { it.label == MetadataLabel.ATTACHED_FILE }.map { it.byteSize })
    }

    @Test
    fun listsThumbnailsPrivateDataAndModificationDates() {
        val builder = PdfSamples.document(pageEntries = "/Thumb 20 0 R /PieceInfo << /Illustrator << /Private 21 0 R >> >> /LastModified (D:20260914120000Z)")
        builder.addStream("/Width 1 /Height 1 /ColorSpace /DeviceGray /BitsPerComponent 8", byteArrayOf(0), number = 20)
        builder.set(21, "<< /AIPrivateData1 (copy of the artwork) >>")
        val items = inspect(builder.build(root))
        assertEquals(listOf(MetadataItem(MetadataCategory.DateTime, MetadataLabel.MODIFICATION_TIME, "2026-09-14T12:00:00Z"),
                            MetadataItem(MetadataCategory.Other, MetadataLabel.PRIVATE_APPLICATION_DATA, "2"),
                            MetadataItem(MetadataCategory.Thumbnail, MetadataLabel.PAGE_THUMBNAILS, "2", 2)),
                     items)
    }

    // The camera fixture has GPS in its EXIF; a PDF made from the photo carries it along.
    @Test
    fun findsExifInJpegImages() {
        val jpeg = harness.fixture("jpeg-camera.jpg")
        val builder = PdfSamples.document(pageCount = 1, pageEntries = "/Resources << /XObject << /Im1 20 0 R /Im2 21 0 R >> >>")
        builder.addStream("/Type /XObject /Subtype /Image /Width 8 /Height 8 /ColorSpace /DeviceRGB /BitsPerComponent 8 /Filter /DCTDecode",
                          jpeg,
                          number = 20)
        builder.addStream("/Type /XObject /Subtype /Image /Width 8 /Height 8 /ColorSpace /DeviceRGB /BitsPerComponent 8 /Filter [/DCTDecode]",
                          latin1("not a JPEG"),
                          number = 21)
        val inspection = handler.inspectDocument(ByteArrayChannel(builder.build(root)))
        harness.assertHas(inspection.items, MetadataCategory.Location, MetadataLabel.GPS, "48.858217, 2.294500")
        assertEquals("1", inspection.items.single { it.label == MetadataLabel.PHOTO_METADATA }.detail)
        assertEquals(1, inspection.uncheckedImageCount)
    }

    @Test
    fun listsEarlierVersionsFirst() {
        val builder = PdfSamples.document()
        builder.set(20, "<< /Author (Alice) >>")
        val original = builder.build("$root /Info 20 0 R")
        val update = PdfBuilder(base = original)
        update.set(20, "<< /Author (Bob) >>")
        val items = inspect(update.build("$root /Info 20 0 R"))
        assertEquals(listOf(MetadataItem(MetadataCategory.Other, MetadataLabel.EARLIER_VERSIONS, "1"),
                            MetadataItem(MetadataCategory.People, MetadataLabel.AUTHOR, "Bob", 3)),
                     items)
    }

    @Test
    fun listsAnAttachmentsDates() {
        val builder = PdfSamples.document(catalogEntries = "/Names << /EmbeddedFiles << /Names [(notes.txt) 21 0 R] >> >>")
        builder.addStream("/Type /EmbeddedFile /Params << /Size 4 /CreationDate (D:20260901080000Z) /ModDate (D:20260902090000Z) >>",
                          latin1("note"),
                          number = 20)
        builder.set(21, "<< /Type /Filespec /F (notes.txt) /EF << /F 20 0 R >> >>")
        val items = inspect(builder.build(root))
        harness.assertHas(items, MetadataCategory.DateTime, MetadataLabel.CREATION_TIME, "2026-09-01T08:00:00Z")
        harness.assertHas(items, MetadataCategory.DateTime, MetadataLabel.MODIFICATION_TIME, "2026-09-02T09:00:00Z")
    }

    @Test
    fun refusesSignedDocuments() {
        val flagged = PdfSamples.document(catalogEntries = "/AcroForm << /Fields [] /SigFlags 3 >>").build(root)
        val signedField = PdfSamples.document(catalogEntries = "/AcroForm << /Fields [20 0 R] >>")
        signedField.set(20, "<< /FT /Sig /T (Signature1) /V 21 0 R >>")
        signedField.set(21, "<< /Type /Sig /Name (Alice Signer) /M (D:20260912) /ByteRange [0 1 2 3] /Contents <00> >>")
        for (bytes in listOf(flagged, signedField.build(root))) {
            val exception = assertThrows(UnsupportedFileException::class.java) { inspect(bytes) }
            assertEquals(UnsupportedReason.Signed, exception.reason)
        }
    }

    // An empty signature field, waiting to be signed, signs nothing.
    @Test
    fun readsAnUnsignedSignatureField() {
        val builder = PdfSamples.document(catalogEntries = "/AcroForm << /Fields [20 0 R] /SigFlags 0 >>")
        builder.set(20, "<< /FT /Sig /T (Signature1) >>")
        assertEquals(emptyList<MetadataItem>(), inspect(builder.build(root)))
    }

    // A packet holding only the PDF/A claim is what a cleaned PDF/A keeps, so it isn't metadata.
    @Test
    fun ignoresXmpWithOnlyThePdfaClaim() {
        val builder = PdfSamples.document(catalogEntries = "/Metadata 20 0 R")
        builder.addStream("/Type /Metadata /Subtype /XML", PdfaIdentification("2", "B", null).toXmp(), number = 20)
        assertEquals(emptyList<MetadataItem>(), inspect(builder.build(root)))
    }

    @Test
    fun listsDataAfterTheEnd() {
        val items = inspect(PdfSamples.document().build(root) + latin1("appended"))
        assertEquals(listOf(MetadataItem(MetadataCategory.EmbeddedMedia, MetadataLabel.END_OF_FILE_DATA, byteSize = 9)), items)
    }

    @Test
    fun findsNothingInACleanDocument() {
        val bytes = PdfSamples.document().build(root)
        val inspection = handler.inspectDocument(ByteArrayChannel(bytes))
        assertEquals(emptyList<MetadataItem>(), inspection.items)
        assertEquals(2, inspection.pageCount)
        assertFalse(inspection.reconstructed)
    }

    // Leaves are counted, so a page tree that lies in /Count or loops back on itself still gives the real number.
    @Test
    fun countsPageLeavesEvenInALoopingTree() {
        val builder = PdfSamples.document(pageCount = 3)
        val pages = (1..3).joinToString(" ") { "${PdfSamples.pageNumber(it)} 0 R" }
        builder.set(PdfSamples.PAGES, "<< /Type /Pages /Kids [$pages 20 0 R] /Count 99 >>")
        builder.set(20, "<< /Type /Pages /Kids [${PdfSamples.PAGES} 0 R] /Count 1 >>")
        assertEquals(3, handler.inspectDocument(ByteArrayChannel(builder.build(root))).pageCount)
    }

    // Every document these tests build must also open in an independent parser with the same pages.
    @Test
    fun builtDocumentsOpenInPdfBox() {
        val builder = PdfSamples.document(pageCount = 3, pageEntries = "/Annots [20 0 R]")
        builder.set(20, "<< /Type /Annot /Subtype /Text /Rect [0 0 10 10] /T (Alice) >>")
        val bytes = builder.build(root, PdfTestLayout.ObjectStreams)
        Loader.loadPDF(bytes).use {
            assertEquals(3, it.numberOfPages)
            assertEquals("Alice", it.getPage(0).annotations.single().cosObject.getString(COSName.T))
        }
        assertTrue(inspect(bytes).isNotEmpty())
    }

    // Without a name the attachment is still listed; without a declared size it takes the stream's.
    @Test
    fun listsAttachmentsWithMissingParts() {
        val builder = PdfSamples.document(catalogEntries = "/Names << /EmbeddedFiles << /Names [(a) 21 0 R (b) 22 0 R (c) 23 0 R (d) 25 0 R] >> >>")
        builder.addStream("/Type /EmbeddedFile", latin1("unnamed"), number = 20)
        builder.set(21, "<< /Type /Filespec /EF << /UF 20 0 R >> >>")
        builder.set(22, "<< /Type /Filespec /F (empty.txt) /EF 5 >>")
        builder.set(23, "<< /Type /Filespec /F (sized.txt) /EF << /F 24 0 R >> >>")
        builder.addStream("/Type /EmbeddedFile /Params << /Size (eleven) >>", latin1("sized"), number = 24)
        builder.set(25, "<< /Type /Filespec /F (huge.txt) /EF << /F 26 0 R >> >>")
        builder.addStream("/Type /EmbeddedFile /Params << /Size 99999999999999999999 >>", latin1("huge"), number = 26)
        val attachments = inspect(builder.build(root)).filter { it.label == MetadataLabel.ATTACHED_FILE }
        assertEquals(setOf("" to 7L, "empty.txt" to 0L, "sized.txt" to 5L, "huge.txt" to 4L), attachments.map { it.detail to it.byteSize }.toSet())
    }

    @Test
    fun skipsWhatDoesntResolveOrHasNoText() {
        val builder = PdfSamples.document(pageEntries = "/Extra 99 0 R /Annots [21 0 R]")
        builder.set(20, "<< /Ghost 99 0 R /Off false >>")
        builder.set(21, "<< /Type /Annot /Subtype /Text /Rect [0 0 10 10] /T () >>")
        val items = inspect(builder.build("$root /Info 20 0 R /ID (not an array)"))
        assertEquals(listOf(MetadataItem(MetadataCategory.Other, "Off", "false", 0)), items)
    }

    @Test
    fun ignoresDocumentIdsAndSignatureFlagsOfTheWrongType() {
        val bytes = PdfSamples.document(catalogEntries = "/AcroForm << /Fields [] /SigFlags /Yes >>").build("$root /ID [1 2]")
        assertEquals(emptyList<MetadataItem>(), inspect(bytes))
    }

    @Test
    fun countsInlineKidsAndSkipsMissingOnes() {
        val builder = PdfSamples.document(pageCount = 1)
        builder.set(PdfSamples.PAGES, "<< /Type /Pages /Kids [${PdfSamples.pageNumber(1)} 0 R << /Type /Page >> 99 0 R] /Count 3 >>")
        assertEquals(2, handler.inspectDocument(ByteArrayChannel(builder.build(root))).pageCount)
    }

    @Test
    fun readsAJpegWhoseFilterArrayHasOtherEntries() {
        val builder = PdfSamples.document(pageCount = 1, pageEntries = "/Resources << /XObject << /Im1 20 0 R >> >>")
        builder.addStream("/Type /XObject /Subtype /Image /Width 8 /Height 8 /ColorSpace /DeviceRGB /BitsPerComponent 8 /Filter [/DCTDecode 5]",
                          harness.fixture("jpeg-camera.jpg"),
                          number = 20)
        harness.assertHas(inspect(builder.build(root)), MetadataCategory.Location, MetadataLabel.GPS, "48.858217, 2.294500")
    }

    @Test
    fun rejectsADocumentWithoutACatalog() {
        assertThrows(MalformedFileException::class.java) { inspect(PdfSamples.document().build("/Root 99 0 R")) }
    }

    private fun inspect(bytes: ByteArray): List<MetadataItem> = harness.inspect(bytes).items

    // endregion Methods
}
