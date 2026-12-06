package com.prateekmahendrakar.metadatawiper.metadata.pdf

import com.prateekmahendrakar.metadatawiper.metadata.MalformedFileException

/*
 * Follows the `/Prev` chain from the section at `startxref`, newest first, so the first entry
 * seen for an object number is the one that counts. Reads classic `xref` tables, xref streams,
 * and hybrid files whose table points at an extra stream through `/XRefStm`.
 */
class PdfCrossReferenceReader(private val input: PdfInput) {

    // region State

    private val parser = PdfObjectParser(input)

    private companion object {
        const val MAX_FIELD_WIDTH = 8
        const val TYPE_FREE = 0L
        const val TYPE_IN_USE = 1L
        const val TYPE_COMPRESSED = 2L
    }

    // endregion State

    // region Methods

    fun read(startXref: Long): PdfCrossReference {
        val entries = HashMap<Int, PdfXrefEntry>()
        val trailer = LinkedHashMap<PdfName, PdfObject>()
        val visited = HashSet<Long>()
        var sectionCount = 0
        var offset: Long? = startXref

        while (offset != null) {
            if (visited.add(offset) == false) {
                throw MalformedFileException("The /Prev chain loops back to $offset")
            }
            if (sectionCount >= PdfLimits.MAX_XREF_SECTIONS) {
                throw MalformedFileException("More than ${PdfLimits.MAX_XREF_SECTIONS} cross-reference sections")
            }
            val sectionTrailer = readSection(offset, entries)
            sectionCount++
            for ((key, value) in sectionTrailer.entries) {
                trailer.putIfAbsent(key, value)
            }
            offset = previousOffset(sectionTrailer)
        }
        return PdfCrossReference(entries, PdfDictionary(trailer), sectionCount)
    }

    private fun previousOffset(trailer: PdfDictionary): Long? {
        val previous = trailer["Prev"] as? PdfNumber ?: return null
        return previous.toLongOrNull() ?: throw MalformedFileException("/Prev isn't an offset")
    }

    // Adds the section's entries to [entries] where no newer one exists, and returns its trailer.
    private fun readSection(offset: Long,
                            entries: MutableMap<Int, PdfXrefEntry>): PdfDictionary {
        if (offset < 0 || offset >= input.size) {
            throw MalformedFileException("Cross-reference offset $offset is outside the file")
        }
        parser.lexer.position = offset
        val first = parser.lexer.peek()
        if (first.isKeyword("xref")) {
            parser.lexer.next()
            val sectionEntries = HashMap<Int, PdfXrefEntry>()
            val trailer = readTable(sectionEntries)
            // In a hybrid file the stream holds the real entries for objects the table marks free.
            val hiddenStream = (trailer["XRefStm"] as? PdfNumber)?.toLongOrNull()
            if (hiddenStream != null) {
                readStream(hiddenStream, entries)
            }
            for ([number, entry] in sectionEntries) {
                entries.putIfAbsent(number, entry)
            }
            return trailer
        }
        if (first.asUnsignedInteger() != null) {
            return readStream(offset, entries)
        }
        throw MalformedFileException("No cross-reference section at $offset")
    }

    private fun readTable(entries: MutableMap<Int, PdfXrefEntry>): PdfDictionary {
        val lexer = parser.lexer
        while (true) {
            val token = lexer.next()
            if (token.isKeyword("trailer")) {
                return parser.parseValue() as? PdfDictionary ?: throw MalformedFileException("Trailer isn't a dictionary")
            }
            val firstNumber = token.asUnsignedInteger()
            val count = lexer.next().asUnsignedInteger()
            if (firstNumber == null || count == null || firstNumber + count > PdfLimits.MAX_OBJECTS) {
                throw MalformedFileException("Bad cross-reference subsection at ${token.start}")
            }
            for (index in 0 until count) {
                val entryOffset = lexer.next().asUnsignedInteger()
                val generation = lexer.next().asUnsignedInteger()
                val kind = lexer.next()
                if (entryOffset == null || generation == null || generation > PdfObjectParser.MAX_GENERATION) {
                    throw MalformedFileException("Bad cross-reference entry at ${kind.start}")
                }
                val entry = when {
                    kind.isKeyword("n") -> PdfInUseEntry(entryOffset, generation.toInt())
                    kind.isKeyword("f") -> PdfFreeEntry
                    else -> throw MalformedFileException("Bad cross-reference entry type at ${kind.start}")
                }
                entries.putIfAbsent((firstNumber + index).toInt(), entry)
            }
        }
    }

    private fun readStream(offset: Long,
                           entries: MutableMap<Int, PdfXrefEntry>): PdfDictionary {
        val stream = parser.parseIndirectObject(offset) { null }.value as? PdfStream
                     ?: throw MalformedFileException("No cross-reference stream at $offset")
        val dictionary = stream.dictionary
        if (dictionary.nameOf("Type") != "XRef") {
            throw MalformedFileException("Stream at $offset isn't a cross-reference stream")
        }
        val widths = integers(dictionary["W"]) ?: throw MalformedFileException("Cross-reference stream has no /W")
        if (widths.size != 3 || widths.any { it !in 0..MAX_FIELD_WIDTH.toLong() }) {
            throw MalformedFileException("Cross-reference stream /W is out of range")
        }
        val size = (dictionary["Size"] as? PdfNumber)?.toLongOrNull()
        if (size == null || size !in 0..PdfLimits.MAX_OBJECTS.toLong()) {
            throw MalformedFileException("Cross-reference stream /Size is out of range")
        }
        val ranges = integers(dictionary["Index"]) ?: listOf(0L, size)
        if (ranges.size % 2 != 0) {
            throw MalformedFileException("Cross-reference stream /Index has an odd length")
        }

        val data = PdfStreamDecoder.decode(input, stream)
        val rowLength = widths.sum().toInt()
        var row = 0
        for (range in ranges.indices step 2) {
            val firstNumber = ranges[range]
            val count = ranges[range + 1]
            if (firstNumber < 0 || count < 0 || firstNumber + count > PdfLimits.MAX_OBJECTS) {
                throw MalformedFileException("Cross-reference stream /Index is out of range")
            }
            for (index in 0 until count) {
                val rowStart = row.toLong() * rowLength
                if (rowStart + rowLength > data.size) {
                    throw MalformedFileException("Cross-reference stream at $offset is shorter than its /Index")
                }
                val type = if (widths[0] == 0L) TYPE_IN_USE else field(data, rowStart.toInt(), widths[0].toInt())
                val second = field(data, (rowStart + widths[0]).toInt(), widths[1].toInt())
                val third = field(data, (rowStart + widths[0] + widths[1]).toInt(), widths[2].toInt())
                entryOf(type, second, third)?.let { entries.putIfAbsent((firstNumber + index).toInt(), it) }
                row++
            }
        }
        return dictionary
    }

    // Unknown types are references to the null object, so they're left out.
    private fun entryOf(type: Long,
                        second: Long,
                        third: Long): PdfXrefEntry? {
        return when (type) {
            TYPE_FREE -> PdfFreeEntry
            TYPE_IN_USE -> PdfInUseEntry(second, third.coerceAtMost(PdfObjectParser.MAX_GENERATION.toLong()).toInt())
            TYPE_COMPRESSED -> {
                if (second > Int.MAX_VALUE || third > Int.MAX_VALUE) {
                    throw MalformedFileException("Compressed object entry is out of range")
                }
                PdfCompressedEntry(second.toInt(), third.toInt())
            }
            else -> null
        }
    }

    private fun field(data: ByteArray,
                      start: Int,
                      width: Int): Long {
        var value = 0L
        for (index in 0 until width) {
            value = (value shl 8) or (data[start + index].toLong() and 0xFF)
        }
        return value
    }

    private fun integers(value: PdfObject?): List<Long>? {
        val array = value as? PdfArray ?: return null
        return array.items.map {
            (it as? PdfNumber)?.toLongOrNull() ?: throw MalformedFileException("Expected an integer array")
        }
    }

    // endregion Methods
}
