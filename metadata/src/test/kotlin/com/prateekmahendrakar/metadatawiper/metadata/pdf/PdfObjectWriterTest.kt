package com.prateekmahendrakar.metadatawiper.metadata.pdf

import com.prateekmahendrakar.metadatawiper.metadata.io.FileSpan
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertThrows
import org.junit.Test

class PdfObjectWriterTest {

    // region State

    // Object 5 is written as 1; every other target is dropped.
    private val writer = PdfObjectWriter { if (it.number == 5) 1 else 0 }

    // endregion State

    // region Methods

    // A bare carriage return would come back as a line feed, so it's written as an escape.
    @Test
    fun escapesLiteralStringsAndWritesHexStringsAsHex() {
        val literal = PdfString("a(b)c\\d\re".toByteArray(Charsets.ISO_8859_1), isHex = false)
        val hex = PdfString(byteArrayOf(0x00, 0x7F, 0xAB.toByte()), isHex = true)
        assertEquals("""(a\(b\)c\\d\re) <007FAB>""", text(PdfArray(listOf(literal, hex))).removeSurrounding("[", "]"))
    }

    @Test
    fun writesEveryKindOfDirectObject() {
        val dictionary = PdfDictionary(mapOf(PdfName("Type", "T#79pe".toByteArray()) to PdfName.of("Catalog"),
                                             PdfName.of("Kept") to PdfReference(5, 0),
                                             PdfName.of("Dropped") to PdfReference(6, 0),
                                             PdfName.of("Values") to PdfArray(listOf(PdfNull, PdfBoolean(true), PdfNumber("-1.5")))))
        assertEquals("<< /T#79pe /Catalog /Kept 1 0 R /Dropped null /Values [null true -1.5] >>", text(dictionary))
    }

    @Test
    fun refusesToWriteAStreamDirectly() {
        val stream = PdfStream(PdfDictionary(emptyMap()), FileSpan(0, 0))
        assertThrows(IllegalArgumentException::class.java) { writer.toBytes(PdfArray(listOf(stream))) }
    }

    // Strings compare by their bytes and their form; names by their decoded value.
    @Test
    fun comparesStringsAndNamesByValue() {
        val string = PdfString(byteArrayOf(1, 2), isHex = false)
        assertEquals(string, PdfString(byteArrayOf(1, 2), isHex = false))
        assertEquals(string.hashCode(), PdfString(byteArrayOf(1, 2), isHex = false).hashCode())
        assertNotEquals(string, PdfString(byteArrayOf(1, 2), isHex = true))
        assertEquals("PdfString(2 bytes)", string.toString())

        assertEquals(PdfName.of("Type"), PdfName("Type", "T#79pe".toByteArray()))
        assertEquals("/Type", PdfName.of("Type").toString())
    }

    private fun text(value: PdfObject): String = String(writer.toBytes(value), Charsets.ISO_8859_1)

    // endregion Methods
}
