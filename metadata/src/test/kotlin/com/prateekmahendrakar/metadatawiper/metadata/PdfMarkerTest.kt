package com.prateekmahendrakar.metadatawiper.metadata

import com.prateekmahendrakar.metadatawiper.metadata.jpeg.JpegTestData
import com.prateekmahendrakar.metadatawiper.metadata.pdf.PdfBuilder
import com.prateekmahendrakar.metadatawiper.metadata.pdf.PdfHandler
import com.prateekmahendrakar.metadatawiper.metadata.pdf.PdfSamples
import org.junit.Test

// A marker in every place a PDF can hold metadata, private data or leftovers.
class PdfMarkerTest {

    // region State

    private val text = MarkerHarness.TEXT
    private val trailer = "/Root ${PdfSamples.CATALOG} 0 R"

    // endregion State

    // region Methods

    @Test
    fun cleansPdf() {
        val plain = PdfSamples.document().build(trailer)
        val info = PdfSamples.document().let { builder ->
            val number = builder.add("<< /Author ($text) >>")
            builder.build("$trailer /Info $number 0 R")
        }
        val xmp = PdfSamples.document(catalogEntries = "/Metadata 50 0 R").let { builder ->
            builder.addStream("/Type /Metadata /Subtype /XML", text.toByteArray(), number = 50)
            builder.build(trailer)
        }
        val orphan = PdfSamples.document().let { builder ->
            builder.add("($text)")
            builder.build(trailer)
        }
        val earlierVersion = PdfBuilder(base = orphan).let { builder ->
            builder.set(PdfSamples.FONT, "<< /Type /Font /Subtype /Type1 /BaseFont /Courier >>")
            builder.build(trailer)
        }
        val base = JpegTestData.fixture("jpeg-clean.jpg")
        fun image(jpeg: ByteArray): ByteArray = PdfSamples.document(pageEntries = "/Extra 50 0 R").let { builder ->
            builder.addStream("/Type /XObject /Subtype /Image /Width 64 /Height 48 /ColorSpace /DeviceRGB /BitsPerComponent 8 /Filter /DCTDecode", jpeg, number = 50)
            builder.build(trailer)
        }
        MarkerHarness(PdfHandler()).assertRemoved(
            mapOf("document info" to info,
                  "XMP" to xmp,
                  "object nothing uses" to orphan,
                  "earlier version" to earlierVersion,
                  "after the end" to plain + text.toByteArray(),
                  "before the header" to text.toByteArray() + '\n'.code.toByte() + plain,
                  "file identifier" to PdfSamples.document().build("$trailer /ID [($text) ($text)]"),
                  "private application data" to PdfSamples.document(pageEntries = "/PieceInfo << /App << /Private ($text) >> >>").build(trailer),
                  "comment author" to PdfSamples.document(pageEntries = "/Annots [<< /Type /Annot /Subtype /Text /Rect [0 0 9 9] /Contents (Hi) /T ($text) >>]").build(trailer),
                  "web capture data" to PdfSamples.document(catalogEntries = "/SpiderInfo << /V 1.0 /C [<< /URL ($text) >>] >>").build(trailer),
                  "layer's creator" to PdfSamples.document(catalogEntries = "/OCProperties << /OCGs [<< /Type /OCG /Name (Layer) /Usage << /CreatorInfo << /Creator ($text) >> >> >>] >>").build(trailer),
                  "photo's comment" to image(JpegTestData.withSegments(base, JpegTestData.segment(0xFE, text.toByteArray()))),
                  "after a photo" to image(base + text.toByteArray())))
    }

    // endregion Methods
}
