package com.prateekmahendrakar.metadatawiper.metadata.pdf

import com.prateekmahendrakar.metadatawiper.metadata.MalformedFileException
import com.prateekmahendrakar.metadatawiper.metadata.io.ByteArrayChannel
import com.prateekmahendrakar.metadatawiper.metadata.io.FileSpan
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertThrows
import org.junit.Test

class PdfObjectStreamTest {

    // region State

    // Objects 7 and 8 at 0 and 3 after the 8-byte header.
    private val data = "7 0 8 3 42 43"

    // endregion State

    // region Methods

    @Test
    fun readsTheObjectsItsHeaderLists() {
        val stream = read(data, "N" to PdfNumber("2"), "First" to PdfNumber("8"))

        assertEquals(listOf(7, 8), stream.objectNumbers)
        assertEquals(PdfNumber("43"), stream.objectAt(1))
        assertNull(stream.numberAt(2))
        assertNull(stream.objectAt(-1))
        assertNull(stream.objectAt(2))
    }

    @Test
    fun rejectsADictionaryOrHeaderThatDoesntAddUp() {
        val n = PdfNumber("2")
        val first = PdfNumber("8")
        val cases = mapOf("another type" to { read(data, "Type" to PdfName.of("XRef"), "N" to n, "First" to first) },
                          "no /N" to { read(data, "First" to first) },
                          "no /First" to { read(data, "N" to n) },
                          "/N a name" to { read(data, "N" to PdfName.of("Two"), "First" to first) },
                          "/N a fraction" to { read(data, "N" to PdfNumber("1.5"), "First" to first) },
                          "/N negative" to { read(data, "N" to PdfNumber("-1"), "First" to first) },
                          "/N past the data" to { read(data, "N" to PdfNumber("100"), "First" to first) },
                          "/First negative" to { read(data, "N" to n, "First" to PdfNumber("-1")) },
                          "/First past the data" to { read(data, "N" to n, "First" to PdfNumber("99")) },
                          "number not an integer" to { read("a 0 8 3 42 43", "N" to n, "First" to first) },
                          "number too large" to { read("99999999999 0 8 3 4", "N" to n, "First" to PdfNumber("19")) },
                          "offset not an integer" to { read("7 x 8 3 42 43", "N" to n, "First" to first) },
                          "offset past the data" to { read("7 0 8 300 42", "N" to n, "First" to first) })
        for ([name, reading] in cases) {
            assertThrows(name, MalformedFileException::class.java) { reading() }
        }
    }

    // The stream as stored, uncompressed, with /Type /ObjStm unless [entries] say otherwise.
    private fun read(data: String,
                     vararg entries: Pair<String, PdfObject>): PdfObjectStream {
        val bytes = data.toByteArray(Charsets.ISO_8859_1)
        val dictionary = PdfDictionary(mapOf(PdfName.of("Type") to PdfName.of("ObjStm")) + entries.associate { PdfName.of(it.first) to it.second })
        return PdfObjectStream.read(PdfInput(ByteArrayChannel(bytes)), PdfStream(dictionary, FileSpan(0, bytes.size.toLong()))) { it }
    }

    // endregion Methods
}
