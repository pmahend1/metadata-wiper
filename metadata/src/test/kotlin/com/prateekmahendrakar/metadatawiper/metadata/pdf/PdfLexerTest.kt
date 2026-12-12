package com.prateekmahendrakar.metadatawiper.metadata.pdf

import com.prateekmahendrakar.metadatawiper.metadata.MalformedFileException
import com.prateekmahendrakar.metadatawiper.metadata.io.ByteArrayChannel
import com.prateekmahendrakar.metadatawiper.metadata.pdf.PdfTestBytes.latin1
import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Assert.assertThrows
import org.junit.Test

class PdfLexerTest {

    // region Methods

    @Test
    fun splitsEachKindOfToken() {
        val tokens = tokens("<< /Name 12 -3.5 .5 (text) <4142> [ true ] >> % comment\nobj")
        assertEquals(listOf(PdfTokenKind.DictionaryStart, PdfTokenKind.Name, PdfTokenKind.Number, PdfTokenKind.Number,
                            PdfTokenKind.Number, PdfTokenKind.LiteralString, PdfTokenKind.HexString, PdfTokenKind.ArrayStart,
                            PdfTokenKind.Keyword, PdfTokenKind.ArrayEnd, PdfTokenKind.DictionaryEnd, PdfTokenKind.Keyword),
                     tokens.map { it.kind })
        assertEquals("obj", tokens.last().text)
    }

    @Test
    fun decodesLiteralStringEscapes() {
        val token = lexer("(a\\(b\\) (nested) \\n\\101\\7z \\\nnext\r\nline)").next()
        assertEquals("a(b) (nested) \nA\u0007z next\nline", token.text)
    }

    @Test
    fun decodesEveryKindOfEscape() {
        val cases = mapOf("(\\r\\t\\b\\f)" to "\r\t\b\u000C",
                          "(a\\\rb\\\r\nc)" to "abc",
                          "(\\!\\8\\ )" to "!8 ",
                          "(\\1 \\12\\1234\\0)" to "\u0001 \nS4\u0000")
        for ([text, decoded] in cases) {
            assertEquals(text, decoded, lexer(text).next().text)
        }
        assertThrows(MalformedFileException::class.java) { lexer("(a\\").next() }
    }

    @Test
    fun keepsANameHashWithoutTwoHexDigits() {
        assertEquals(listOf("A#4G", "A#G4"), tokens("/A#4G /A#G4").map { it.text })
    }

    @Test
    fun endsACommentAtACarriageReturn() {
        assertEquals("obj", lexer("% comment\robj").next().text)
    }

    @Test
    fun rejectsATokenPastThe16MiBLimit() {
        val lexer = PdfLexer(PdfInput(ByteArrayChannel(ByteArray(16 * 1024 * 1024 + 1) { 'a'.code.toByte() })))
        assertThrows(MalformedFileException::class.java) { lexer.next() }
    }

    @Test
    fun decodesHexStringsWithSpacesAndAnOddDigit() {
        assertArrayEquals(byteArrayOf(0x41, 0x42, 0x40), lexer("<41 42\n4>").next().bytes)
    }

    @Test
    fun decodesNameEscapesAndKeepsTheRawForm() {
        val token = lexer("/A#20B#").next()
        assertEquals("A B#", token.text)
        assertEquals("A#20B#", String(token.raw, Charsets.ISO_8859_1))
        assertEquals(PdfName.of("Type"), PdfName(lexer("/T#79pe").next().text, ByteArray(0)))
    }

    @Test
    fun rejectsUnclosedStrings() {
        assertThrows(MalformedFileException::class.java) { lexer("(never closed").next() }
        assertThrows(MalformedFileException::class.java) { lexer("<4142").next() }
        assertThrows(MalformedFileException::class.java) { lexer("<41G2>").next() }
    }

    @Test
    fun endsWithEndOfFile() {
        val lexer = lexer("  % only a comment")
        assertEquals(PdfTokenKind.EndOfFile, lexer.next().kind)
        assertEquals(PdfTokenKind.EndOfFile, lexer.next().kind)
    }

    private fun lexer(text: String): PdfLexer = PdfLexer(PdfInput(ByteArrayChannel(latin1(text))))

    private fun tokens(text: String): List<PdfToken> {
        val lexer = lexer(text)
        return generateSequence { lexer.next().takeIf { it.kind != PdfTokenKind.EndOfFile } }.toList()
    }

    // endregion Methods
}
