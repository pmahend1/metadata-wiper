package com.prateekmahendrakar.metadatawiper.metadata.pdf

import com.prateekmahendrakar.metadatawiper.metadata.MalformedFileException

/*
 * Rebuilds what the cross-reference would have said by scanning the whole file for
 * `n g obj`, keeping the last definition of each number, as readers do when the xref is
 * missing or wrong. Objects inside object streams are added for numbers that have no plain
 * definition.
 */
class PdfReconstructor(private val input: PdfInput) {

    // region State

    private val objKeyword = "obj".toByteArray(Charsets.US_ASCII)
    private val trailerKeyword = "trailer".toByteArray(Charsets.US_ASCII)

    private companion object {
        const val MAX_DIGITS = 10
    }

    // endregion State

    // region Methods

    // Object number to the offset of its last `n g obj` header.
    fun scanObjectOffsets(): Map<Int, PdfInUseEntry> {
        val offsets = HashMap<Int, PdfInUseEntry>()
        input.scan(objKeyword, 0) { match ->
            val header = headerBefore(match)
            if (header != null && isTokenEnd(match + objKeyword.size)) {
                offsets[header.first] = PdfInUseEntry(header.second, 0)
                if (offsets.size > PdfLimits.MAX_OBJECTS) {
                    throw MalformedFileException("More than ${PdfLimits.MAX_OBJECTS} objects")
                }
            }
            true
        }
        return offsets
    }

    /*
     * The entries and trailer for a file whose xref can't be used. The trailer is the last
     * `trailer` dictionary with a /Root, else the last xref stream with one. A file with
     * neither has no document to read.
     */
    fun reconstruct(): PdfCrossReference {
        val plain = scanObjectOffsets()
        val entries = HashMap<Int, PdfXrefEntry>(plain)
        val parser = PdfObjectParser(input)
        val lengthOf = { reference: PdfReference -> lengthFromOffsets(reference, plain) }
        var streamTrailer: PdfDictionary? = null

        for ([number, entry] in plain.entries.sortedBy { it.value.offset }) {
            val value = try {
                parser.parseIndirectObject(entry.offset, lengthOf).value
            } catch (_: MalformedFileException) {
                continue
            }
            val stream = value as? PdfStream ?: continue
            when (stream.dictionary.nameOf("Type")) {
                "XRef" -> if (stream.dictionary.containsKey("Root")) {
                    streamTrailer = stream.dictionary
                }
                "ObjStm" -> addCompressedObjects(number, stream, plain, entries)
            }
        }

        val trailer = lastTrailerWithRoot() ?: streamTrailer ?: throw MalformedFileException("No trailer with a /Root")
        return PdfCrossReference(entries, trailer, sectionCount = 0)
    }

    private fun addCompressedObjects(streamNumber: Int,
                                     stream: PdfStream,
                                     plain: Map<Int, PdfInUseEntry>,
                                     entries: MutableMap<Int, PdfXrefEntry>) {
        val objectStream = try {
            PdfObjectStream.read(input, stream) { it }
        } catch (_: MalformedFileException) {
            return
        }
        objectStream.objectNumbers.forEachIndexed { index, number ->
            if (plain.containsKey(number) == false) {
                entries[number] = PdfCompressedEntry(streamNumber, index)
            }
        }
    }

    private fun lengthFromOffsets(reference: PdfReference,
                                  plain: Map<Int, PdfInUseEntry>): Long? {
        val entry = plain[reference.number] ?: return null
        return try {
            (PdfObjectParser(input).parseIndirectObject(entry.offset) { null }.value as? PdfNumber)?.toLongOrNull()
        } catch (_: MalformedFileException) {
            null
        }
    }

    private fun lastTrailerWithRoot(): PdfDictionary? {
        val offsets = mutableListOf<Long>()
        input.scan(trailerKeyword, 0) {
            offsets += it
            true
        }
        val parser = PdfObjectParser(input)
        for (offset in offsets.asReversed()) {
            parser.lexer.position = offset + trailerKeyword.size
            val trailer = try {
                parser.parseValue() as? PdfDictionary
            } catch (_: MalformedFileException) {
                null
            }
            if (trailer != null && trailer.containsKey("Root")) {
                return trailer
            }
        }
        return null
    }

    // `number generation` ending just before the `obj` at [match], as (number, offset of number).
    private fun headerBefore(match: Long): Pair<Int, Long>? {
        var position = match - 1
        if (PdfSyntax.isWhiteSpace(input.byteAt(position)) == false) {
            return null
        }
        position = skipWhiteSpaceBackwards(position)
        val generationStart = digitsStart(position) ?: return null
        position = generationStart - 1
        if (PdfSyntax.isWhiteSpace(input.byteAt(position)) == false) {
            return null
        }
        position = skipWhiteSpaceBackwards(position)
        val numberStart = digitsStart(position) ?: return null
        if (numberStart > 0 && isTokenEnd(numberStart - 1) == false) {
            return null
        }
        var number = 0L
        for (offset in numberStart..position) {
            number = number * 10 + (input.byteAt(offset) - '0'.code)
        }
        if (number > Int.MAX_VALUE) {
            return null
        }
        return number.toInt() to numberStart
    }

    private fun skipWhiteSpaceBackwards(from: Long): Long {
        var position = from
        while (position >= 0 && PdfSyntax.isWhiteSpace(input.byteAt(position))) {
            position--
        }
        return position
    }

    // The start of the run of digits ending at [end], or null when there's none (or it's implausibly long).
    private fun digitsStart(end: Long): Long? {
        var position = end
        while (position >= 0 && PdfSyntax.isDigit(input.byteAt(position)) && end - position < MAX_DIGITS) {
            position--
        }
        return if (position == end) null else position + 1
    }

    private fun isTokenEnd(offset: Long): Boolean {
        val byte = input.byteAt(offset)
        return byte < 0 || PdfSyntax.isWhiteSpace(byte) || PdfSyntax.isDelimiter(byte)
    }

    // endregion Methods
}
