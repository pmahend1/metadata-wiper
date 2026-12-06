package com.prateekmahendrakar.metadatawiper.metadata.pdf

import com.prateekmahendrakar.metadatawiper.metadata.MalformedFileException
import com.prateekmahendrakar.metadatawiper.metadata.io.ByteArrayChannel

/*
 * A decoded `/Type /ObjStm`: N pairs of object number and offset, then the objects themselves
 * from /First on. Objects are parsed when asked for, from the decoded bytes in memory, which
 * FlateDecoder caps at 64 MB.
 */
class PdfObjectStream(private val numbers: IntArray,
                      private val offsets: LongArray,
                      private val first: Long,
                      decoded: ByteArray) {

    // region State

    private val parser = PdfObjectParser(PdfInput(ByteArrayChannel(decoded)))

    val objectNumbers: List<Int>
        get() = numbers.toList()

    companion object {

        fun read(input: PdfInput,
                 stream: PdfStream,
                 resolve: (PdfObject?) -> PdfObject?): PdfObjectStream {
            val dictionary = stream.dictionary
            val count = (resolve(dictionary["N"]) as? PdfNumber)?.toLongOrNull()
            val first = (resolve(dictionary["First"]) as? PdfNumber)?.toLongOrNull()
            if (dictionary.nameOf("Type") != "ObjStm" || count == null || first == null) {
                throw MalformedFileException("Object stream at ${stream.data.start} has no /N or /First")
            }
            val decoded = PdfStreamDecoder.decode(input, stream, resolve)
            // Each pair takes at least four bytes (`1 2 ` is the shortest), which bounds /N by the data.
            if (count !in 0..decoded.size / 4L || first !in 0..decoded.size.toLong()) {
                throw MalformedFileException("Object stream at ${stream.data.start} has /N or /First out of range")
            }

            val lexer = PdfLexer(PdfInput(ByteArrayChannel(decoded)))
            val numbers = IntArray(count.toInt())
            val offsets = LongArray(count.toInt())
            for (index in 0 until count.toInt()) {
                val number = lexer.next().asUnsignedInteger()
                val offset = lexer.next().asUnsignedInteger()
                if (number == null || number > Int.MAX_VALUE || offset == null || first + offset > decoded.size) {
                    throw MalformedFileException("Object stream at ${stream.data.start} has a bad header")
                }
                numbers[index] = number.toInt()
                offsets[index] = offset
            }
            return PdfObjectStream(numbers, offsets, first, decoded)
        }
    }

    // endregion State

    // region Methods

    fun numberAt(index: Int): Int? = numbers.getOrNull(index)

    fun objectAt(index: Int): PdfObject? {
        if (index !in numbers.indices) {
            return null
        }
        parser.lexer.position = first + offsets[index]
        return parser.parseValue()
    }

    // endregion Methods
}
