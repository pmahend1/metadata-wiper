package com.prateekmahendrakar.metadatawiper.metadata.pdf

import com.prateekmahendrakar.metadatawiper.metadata.MalformedFileException
import com.prateekmahendrakar.metadatawiper.metadata.UnsupportedFileException
import com.prateekmahendrakar.metadatawiper.metadata.io.ByteArrayChannel
import com.prateekmahendrakar.metadatawiper.metadata.io.FileSpan
import com.prateekmahendrakar.metadatawiper.metadata.pdf.PdfTestBytes.deflate
import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertThrows
import org.junit.Test

class PdfStreamDecoderTest {

    // region State

    private val data = "<x:xmpmeta/>".toByteArray()
    private val flate = PdfName.of("FlateDecode")

    // endregion State

    // region Methods

    @Test
    fun readsEachWayOfNamingTheFilters() {
        val cases = listOf(mapOf("Filter" to PdfNull) to data,
                           mapOf("Filter" to PdfName.of("Fl")) to deflate(data),
                           mapOf("Filter" to PdfArray(listOf(flate)), "DecodeParms" to PdfArray(listOf(PdfDictionary(emptyMap())))) to deflate(data))
        for ([entries, stored] in cases) {
            assertArrayEquals(entries.toString(), data, decode(stored, entries))
        }
    }

    @Test
    fun rejectsFiltersItCantUse() {
        assertThrows(MalformedFileException::class.java) { decode(data, mapOf("Filter" to PdfNumber("1"))) }
        assertThrows(UnsupportedFileException::class.java) { decode(data, mapOf("Filter" to PdfArray(listOf(flate, PdfName.of("ASCIIHexDecode"))))) }
    }

    // Too long to be structure, and longer than inflating one could give, so it isn't even read.
    @Test
    fun rejectsAStreamLongerThanTheOutputCap() {
        val stream = PdfStream(PdfDictionary(emptyMap()), FileSpan(0, FlateDecoder.MAX_OUTPUT_SIZE + 1L))
        assertThrows(MalformedFileException::class.java) { PdfStreamDecoder.decode(PdfInput(ByteArrayChannel(data)), stream) }
    }

    private fun decode(stored: ByteArray,
                       entries: Map<String, PdfObject>): ByteArray {
        val stream = PdfStream(PdfDictionary(entries.mapKeys { PdfName.of(it.key) }), FileSpan(0, stored.size.toLong()))
        return PdfStreamDecoder.decode(PdfInput(ByteArrayChannel(stored)), stream)
    }

    // endregion Methods
}
