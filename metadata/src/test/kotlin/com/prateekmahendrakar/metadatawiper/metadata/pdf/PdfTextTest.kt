package com.prateekmahendrakar.metadatawiper.metadata.pdf

import org.junit.Assert.assertEquals
import org.junit.Test

class PdfTextTest {

    // region Methods

    @Test
    fun decodesEachTextEncoding() {
        assertEquals("Zoë", PdfText.decode(byteArrayOf(0xFE.toByte(), 0xFF.toByte(), 0, 'Z'.code.toByte(), 0, 'o'.code.toByte(), 0, 0xEB.toByte())))
        assertEquals("Zoë", PdfText.decode(byteArrayOf(0xEF.toByte(), 0xBB.toByte(), 0xBF.toByte()) + "Zoë".toByteArray()))
        assertEquals("“Quote” — €5 Zoë", PdfText.decode(byteArrayOf(0x8D.toByte()) + "Quote".toByteArray() +
                                                              byteArrayOf(0x8E.toByte(), 0x20, 0x84.toByte(), 0x20, 0xA0.toByte()) +
                                                              "5 Zo".toByteArray() + byteArrayOf(0xEB.toByte())))
    }

    @Test
    fun dropsLanguageEscapes() {
        val text = byteArrayOf(0xFE.toByte(), 0xFF.toByte(), 0, 0x1B, 0, 'e'.code.toByte(), 0, 'n'.code.toByte(), 0, 0x1B, 0, 'H'.code.toByte(), 0, 'i'.code.toByte())
        assertEquals("Hi", PdfText.decode(text))
    }

    @Test
    fun formatsDates() {
        assertEquals("2026-11-26T10:15:30+01:00", PdfText.formatDate("D:20261126101530+01'00'"))
        assertEquals("2026-11-26T10:15:30-05:30", PdfText.formatDate("D:20261126101530-05'30"))
        assertEquals("2026-11-26T10:15:30Z", PdfText.formatDate("D:20261126101530Z"))
        assertEquals("2026-01-01T00:00:00", PdfText.formatDate("D:2026"))
        assertEquals("yesterday", PdfText.formatDate("yesterday"))
        assertEquals("D:20261399", PdfText.formatDate("D:20261399"))
    }

    // endregion Methods
}
