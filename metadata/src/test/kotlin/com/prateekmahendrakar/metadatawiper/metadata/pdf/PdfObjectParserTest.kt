package com.prateekmahendrakar.metadatawiper.metadata.pdf

import com.prateekmahendrakar.metadatawiper.metadata.MalformedFileException
import com.prateekmahendrakar.metadatawiper.metadata.io.ByteArrayChannel
import com.prateekmahendrakar.metadatawiper.metadata.io.FileSpan
import com.prateekmahendrakar.metadatawiper.metadata.pdf.PdfTestBytes.latin1
import org.junit.Assert.assertEquals
import org.junit.Assert.assertThrows
import org.junit.Assert.assertTrue
import org.junit.Test

class PdfObjectParserTest {

    // region Methods

    @Test
    fun parsesNestedValuesAndReferences() {
        val value = parse("<< /Kids [3 0 R 4 0 R] /Count 2 /Flag true /None null /Mixed [1 2 (x)] >>") as PdfDictionary
        assertEquals(PdfArray(listOf(PdfReference(3, 0), PdfReference(4, 0))), value["Kids"])
        assertEquals(PdfNumber("2"), value["Count"])
        assertEquals(PdfBoolean(true), value["Flag"])
        assertEquals(PdfNull, value["None"])
        assertEquals(PdfArray(listOf(PdfNumber("1"), PdfNumber("2"), PdfString(latin1("x"), isHex = false))), value["Mixed"])
    }

    @Test
    fun acceptsNestingUpToTheLimit() {
        val depth = PdfObjectParser.MAX_DEPTH
        assertTrue(parse("[".repeat(depth) + "]".repeat(depth)) is PdfArray)
        assertThrows(MalformedFileException::class.java) { parse("[".repeat(depth + 1) + "]".repeat(depth + 1)) }
    }

    // Recursion would overflow the stack long before 10,000 levels; the parser stops at its limit instead.
    @Test
    fun rejectsTenThousandNestedArraysQuickly() {
        val started = System.nanoTime()
        assertThrows(MalformedFileException::class.java) { parse("[".repeat(10_000) + "]".repeat(10_000)) }
        assertTrue(System.nanoTime() - started < 1_000_000_000L)
    }

    @Test
    fun rejectsUnbalancedContainersAndOddDictionaries() {
        assertThrows(MalformedFileException::class.java) { parse("[1 2 >>") }
        assertThrows(MalformedFileException::class.java) { parse("<< /Key >>") }
        assertThrows(MalformedFileException::class.java) { parse("<< (not a name) 1 >>") }
        assertThrows(MalformedFileException::class.java) { parse("[1 2") }
    }

    @Test
    fun readsAStreamByItsLength() {
        val text = "7 0 obj\n<< /Length 5 >>\nstream\nhello\nendstream\nendobj"
        val found = PdfObjectParser(input(text)).parseIndirectObject(0) { null }
        assertEquals(7, found.number)
        assertEquals(span(text, "hello"), (found.value as PdfStream).data)
    }

    @Test
    fun fallsBackToEndStreamWhenTheLengthIsWrong() {
        val text = "7 0 obj\n<< /Length 999 >>\nstream\nhello world\r\nendstream\nendobj"
        val stream = PdfObjectParser(input(text)).parseIndirectObject(0) { null }.value as PdfStream
        assertEquals(span(text, "hello world"), stream.data)
    }

    @Test
    fun readsAnIndirectLength() {
        val text = "7 0 obj\n<< /Length 8 0 R >>\nstream\nhello\nendstream\nendobj"
        val stream = PdfObjectParser(input(text)).parseIndirectObject(0) { if (it == PdfReference(8, 0)) 5 else null }.value as PdfStream
        assertEquals(span(text, "hello"), stream.data)
    }

    @Test
    fun rejectsAStreamWithoutEndStream() {
        assertThrows(MalformedFileException::class.java) {
            PdfObjectParser(input("7 0 obj\n<< >>\nstream\nhello")).parseIndirectObject(0) { null }
        }
        assertThrows(MalformedFileException::class.java) {
            PdfObjectParser(input("7 0 junk")).parseIndirectObject(0) { null }
        }
    }

    private fun input(text: String): PdfInput = PdfInput(ByteArrayChannel(latin1(text)))

    private fun parse(text: String): PdfObject = PdfObjectParser(input(text)).parseValue()

    private fun span(text: String,
                     data: String): FileSpan {
        val start = text.indexOf(data).toLong()
        return FileSpan(start, start + data.length)
    }

    // endregion Methods
}
