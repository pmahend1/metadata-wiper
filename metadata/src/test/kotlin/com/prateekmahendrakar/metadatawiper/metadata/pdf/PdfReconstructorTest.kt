package com.prateekmahendrakar.metadatawiper.metadata.pdf

import com.prateekmahendrakar.metadatawiper.metadata.io.ByteArrayChannel
import com.prateekmahendrakar.metadatawiper.metadata.pdf.PdfTestBytes.latin1
import org.junit.Assert.assertEquals
import org.junit.Test

class PdfReconstructorTest {

    // region Methods

    @Test
    fun findsOnlyHeadersThatStandAlone() {
        val cases = mapOf("1 0 obj" to mapOf(1 to PdfInUseEntry(0, 0)),
                          " 0 obj" to emptyMap(),
                          "x1 0 obj" to emptyMap(),
                          "12345678901 0 obj" to emptyMap(),
                          "1 0obj 2 0 obj" to mapOf(2 to PdfInUseEntry(7, 0)))
        for ([text, offsets] in cases) {
            assertEquals(text, offsets, reconstructor(text).scanObjectOffsets())
        }
    }

    // A plain object wins over a copy of it in an object stream; a /Length that isn't a number is ignored.
    @Test
    fun prefersPlainObjectsAndIgnoresLengthsThatArentNumbers() {
        val text = "%PDF-1.7\n" +
                   "1 0 obj << /Type /Catalog >> endobj\n" +
                   "5 0 obj (plain) endobj\n" +
                   "9 0 obj /Name endobj\n" +
                   "10 0 obj << /Type /ObjStm /N 2 /First 8 /Length 9 0 R >>\nstream\n5 0 6 9 (packed) (six)\nendstream\nendobj\n" +
                   "trailer << /Root 1 0 R >>\n"
        val entries = reconstructor(text).reconstruct().entries

        assertEquals(PdfInUseEntry(text.indexOf("5 0 obj").toLong(), 0), entries[5])
        assertEquals(PdfCompressedEntry(10, 1), entries[6])
    }

    private fun reconstructor(text: String): PdfReconstructor = PdfReconstructor(PdfInput(ByteArrayChannel(latin1(text))))

    // endregion Methods
}
