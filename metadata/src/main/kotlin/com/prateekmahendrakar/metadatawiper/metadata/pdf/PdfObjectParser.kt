package com.prateekmahendrakar.metadatawiper.metadata.pdf

import com.prateekmahendrakar.metadatawiper.metadata.MalformedFileException
import com.prateekmahendrakar.metadatawiper.metadata.io.FileSpan

/*
 * Builds objects from tokens with an explicit stack rather than recursion, so a file of
 * 10,000 nested arrays fails at MAX_DEPTH instead of overflowing the thread's stack.
 */
class PdfObjectParser(private val input: PdfInput) {

    // region State

    val lexer = PdfLexer(input)

    companion object {
        const val MAX_DEPTH = 128
        const val MAX_GENERATION = 65_535

        private val streamKeyword = "stream".toByteArray(Charsets.US_ASCII)
        private val endStreamKeyword = "endstream".toByteArray(Charsets.US_ASCII)
    }

    // endregion State

    // region Methods

    // The direct object at the lexer's position.
    fun parseValue(): PdfObject {
        val open = ArrayDeque<OpenContainer>()
        while (true) {
            val token = lexer.next()
            val value: PdfObject = when (token.kind) {
                PdfTokenKind.ArrayStart, PdfTokenKind.DictionaryStart -> {
                    if (open.size >= MAX_DEPTH) {
                        throw MalformedFileException("Objects nest deeper than $MAX_DEPTH levels at ${token.start}")
                    }
                    open.addLast(OpenContainer(token.kind == PdfTokenKind.DictionaryStart, token.start))
                    continue
                }
                PdfTokenKind.ArrayEnd -> closeContainer(open, isDictionary = false, token)
                PdfTokenKind.DictionaryEnd -> closeContainer(open, isDictionary = true, token)
                PdfTokenKind.Number -> numberOrReference(token)
                PdfTokenKind.Name -> PdfName(token.text, token.raw)
                PdfTokenKind.LiteralString -> PdfString(token.bytes, isHex = false)
                PdfTokenKind.HexString -> PdfString(token.bytes, isHex = true)
                PdfTokenKind.Keyword -> keyword(token)
                PdfTokenKind.EndOfFile -> throw MalformedFileException("The file ended inside an object")
            }
            val container = open.lastOrNull() ?: return value
            container.items += value
        }
    }

    /*
     * The object whose `n g obj` starts at [offset]. A stream's length comes from /Length,
     * through [lengthOf] when it's a reference; when that's missing or wrong (common), the
     * data runs to the next `endstream`, as readers take it.
     */
    fun parseIndirectObject(offset: Long,
                            lengthOf: (PdfReference) -> Long?): PdfIndirectObject {
        lexer.position = offset
        val number = lexer.next().asUnsignedInteger()
        val generation = lexer.next().asUnsignedInteger()
        if (number == null || number > Int.MAX_VALUE || generation == null || generation > MAX_GENERATION) {
            throw MalformedFileException("No object header at $offset")
        }
        if (lexer.next().isKeyword("obj") == false) {
            throw MalformedFileException("No 'obj' keyword at $offset")
        }
        val value = parseValue()

        lexer.skipWhiteSpaceAndComments()
        val keywordStart = lexer.position
        val isStream = input.startsWith(keywordStart, streamKeyword) &&
                       PdfSyntax.isDigit(input.byteAt(keywordStart + streamKeyword.size)) == false &&
                       isRegularLetter(input.byteAt(keywordStart + streamKeyword.size)) == false
        if (isStream == false) {
            return PdfIndirectObject(number.toInt(), generation.toInt(), value, offset)
        }
        val dictionary = value as? PdfDictionary ?: throw MalformedFileException("Stream at $offset has no dictionary")
        val data = streamData(dictionary, keywordStart + streamKeyword.size, lengthOf)
        lexer.position = data.end
        return PdfIndirectObject(number.toInt(), generation.toInt(), PdfStream(dictionary, data), offset)
    }

    private fun streamData(dictionary: PdfDictionary,
                           afterKeyword: Long,
                           lengthOf: (PdfReference) -> Long?): FileSpan {
        val start = afterKeyword + endOfLineLength(afterKeyword)
        val declared = when (val length = dictionary["Length"]) {
            is PdfNumber -> length.toLongOrNull()
            is PdfReference -> lengthOf(length)
            else -> null
        }
        if (declared != null && declared >= 0 && declared <= input.size - start && isFollowedByEndStream(start + declared)) {
            return FileSpan(start, start + declared)
        }

        val endStream = input.indexOf(endStreamKeyword, start)
        if (endStream < 0) {
            throw MalformedFileException("Stream at $start has no 'endstream'")
        }
        // The end of line before `endstream` isn't part of the data.
        var end = endStream
        if (end > start && input.byteAt(end - 1) == '\n'.code) {
            end--
        }
        if (end > start && input.byteAt(end - 1) == '\r'.code) {
            end--
        }
        return FileSpan(start, end)
    }

    // CR LF or LF, as the specification says; a lone CR is accepted too, as readers do.
    private fun endOfLineLength(offset: Long): Int {
        return when (input.byteAt(offset)) {
            '\r'.code -> if (input.byteAt(offset + 1) == '\n'.code) 2 else 1
            '\n'.code -> 1
            else -> 0
        }
    }

    private fun isFollowedByEndStream(offset: Long): Boolean {
        var position = offset
        while (PdfSyntax.isWhiteSpace(input.byteAt(position))) {
            position++
        }
        return input.startsWith(position, endStreamKeyword)
    }

    private fun isRegularLetter(byte: Int): Boolean = byte in 'a'.code..'z'.code || byte in 'A'.code..'Z'.code

    // `n g R` is a reference; any other integer is just a number, and the tokens after it are read again.
    private fun numberOrReference(token: PdfToken): PdfObject {
        val number = token.asUnsignedInteger()
        if (number == null || number > Int.MAX_VALUE) {
            return PdfNumber(token.text)
        }
        val afterNumber = lexer.position
        val generation = lexer.next().asUnsignedInteger()
        if (generation != null && generation <= MAX_GENERATION && lexer.next().isKeyword("R")) {
            return PdfReference(number.toInt(), generation.toInt())
        }
        lexer.position = afterNumber
        return PdfNumber(token.text)
    }

    private fun keyword(token: PdfToken): PdfObject {
        return when (token.text) {
            "true" -> PdfBoolean(true)
            "false" -> PdfBoolean(false)
            "null" -> PdfNull
            else -> throw MalformedFileException("Unexpected '${token.text.take(32)}' at ${token.start}")
        }
    }

    private fun closeContainer(open: ArrayDeque<OpenContainer>,
                               isDictionary: Boolean,
                               token: PdfToken): PdfObject {
        val container = open.removeLastOrNull()
        if (container == null || container.isDictionary != isDictionary) {
            throw MalformedFileException("Unbalanced ${if (isDictionary) "'>>'" else "']'"} at ${token.start}")
        }
        if (isDictionary == false) {
            return PdfArray(container.items)
        }
        if (container.items.size % 2 != 0) {
            throw MalformedFileException("Dictionary at ${container.start} has a key without a value")
        }
        val entries = LinkedHashMap<PdfName, PdfObject>()
        for (index in container.items.indices step 2) {
            val key = container.items[index] as? PdfName
                      ?: throw MalformedFileException("Dictionary at ${container.start} has a key that isn't a name")
            entries[key] = container.items[index + 1]
        }
        return PdfDictionary(entries)
    }

    // endregion Methods
}
