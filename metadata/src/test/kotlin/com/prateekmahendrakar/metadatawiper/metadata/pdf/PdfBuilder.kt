package com.prateekmahendrakar.metadatawiper.metadata.pdf

import com.prateekmahendrakar.metadatawiper.metadata.pdf.PdfTestBytes.deflate
import com.prateekmahendrakar.metadatawiper.metadata.pdf.PdfTestBytes.latin1
import java.io.ByteArrayOutputStream

/*
 * Writes small PDFs object by object, in each cross-reference layout the reader handles. With
 * [base], the objects are appended to it as an incremental update whose section points back
 * at the base's through /Prev. Bodies are PDF syntax as text (ISO-8859-1).
 */
class PdfBuilder(private val base: ByteArray? = null,
                 private val version: String = "1.7") {

    // region State

    private val bodies = sortedMapOf<Int, ByteArray>()
    private val streams = mutableSetOf<Int>()

    private companion object {
        const val OFFSET_WIDTH = 4
        const val INDEX_WIDTH = 2
        const val ROW_LENGTH = 1 + OFFSET_WIDTH + INDEX_WIDTH
        const val PNG_UP = 2
    }

    // endregion State

    // region Methods

    fun nextNumber(): Int = (bodies.keys.maxOrNull() ?: 0) + 1

    fun add(body: String): Int = set(nextNumber(), body)

    fun set(number: Int,
            body: String): Int {
        bodies[number] = latin1(body)
        streams -= number
        return number
    }

    // [entries] go inside the stream's dictionary; /Length is the data's unless [length] says otherwise ("9 0 R", a wrong number).
    fun addStream(entries: String,
                  data: ByteArray,
                  length: String = data.size.toString(),
                  number: Int = nextNumber()): Int {
        val body = ByteArrayOutputStream()
        body.write(latin1("<< $entries /Length $length >>\nstream\n"))
        body.write(data)
        body.write(latin1("\nendstream"))
        bodies[number] = body.toByteArray()
        streams += number
        return number
    }

    /*
     * The finished file. [trailer] holds extra trailer entries (/Root, /Info, /ID); /Size and
     * /Prev are added. [wrongOffsets] lists objects whose xref entry should point 7 bytes off,
     * as broken writers do.
     */
    fun build(trailer: String,
              layout: PdfTestLayout = PdfTestLayout.Table,
              wrongOffsets: Set<Int> = emptySet()): ByteArray {
        val output = ByteArrayOutputStream()
        if (base == null) {
            output.write(latin1("%PDF-$version\n%âãÏÓ\n"))
        } else {
            output.write(base)
            if (base.last() != '\n'.code.toByte()) {
                output.write('\n'.code)
            }
        }

        val compressed = when (layout) {
            PdfTestLayout.ObjectStreams, PdfTestLayout.Hybrid -> bodies.keys.filter { it !in streams && it != rootNumber(trailer) }
            else -> emptyList()
        }
        val offsets = sortedMapOf<Int, Long>()
        for ((number, body) in bodies) {
            if (number in compressed) {
                continue
            }
            offsets[number] = output.size().toLong()
            writeObject(output, number, body)
        }
        val objectStreamNumber = nextNumber()
        if (compressed.isNotEmpty()) {
            offsets[objectStreamNumber] = output.size().toLong()
            writeObject(output, objectStreamNumber, objectStream(compressed))
        }
        val shifted = offsets.mapValues { if (it.key in wrongOffsets) it.value + 7 else it.value }
        val size = (offsets.keys + compressed + objectStreamNumber).max() + 2
        val previous = base?.let { "/Prev ${startXrefOf(it)}" } ?: ""

        when (layout) {
            PdfTestLayout.Table -> {
                val xref = output.size()
                output.write(latin1(table(shifted)))
                output.write(latin1("trailer\n<< /Size $size $trailer $previous >>\nstartxref\n$xref\n%%EOF\n"))
            }
            PdfTestLayout.Stream, PdfTestLayout.ObjectStreams -> {
                val xrefNumber = size - 1
                val xref = output.size().toLong()
                val rows = shifted.mapValues { inUseRow(it.value) } +
                           compressed.withIndex().associate { it.value to compressedRow(objectStreamNumber, it.index) } +
                           (xrefNumber to inUseRow(xref))
                writeObject(output, xrefNumber, xrefStream(rows, "/Size $size $trailer $previous"))
                output.write(latin1("startxref\n$xref\n%%EOF\n"))
            }
            PdfTestLayout.Hybrid -> {
                val hiddenNumber = size - 1
                val hidden = output.size().toLong()
                val rows = compressed.withIndex().associate { it.value to compressedRow(objectStreamNumber, it.index) }
                writeObject(output, hiddenNumber, xrefStream(rows, "/Size $size"))
                val xref = output.size()
                output.write(latin1(table(shifted + (hiddenNumber to hidden))))
                output.write(latin1("trailer\n<< /Size $size $trailer $previous /XRefStm $hidden >>\nstartxref\n$xref\n%%EOF\n"))
            }
            PdfTestLayout.None -> output.write(latin1("trailer\n<< /Size $size $trailer >>\n%%EOF\n"))
        }
        return output.toByteArray()
    }

    private fun writeObject(output: ByteArrayOutputStream,
                            number: Int,
                            body: ByteArray) {
        output.write(latin1("$number 0 obj\n"))
        output.write(body)
        output.write(latin1("\nendobj\n"))
    }

    // One subsection per object, plus object 0 for a file that isn't an update.
    private fun table(offsets: Map<Int, Long>): String {
        val text = StringBuilder("xref\n")
        if (base == null) {
            text.append("0 1\n0000000000 65535 f \n")
        }
        for ((number, offset) in offsets) {
            text.append("$number 1\n").append("%010d 00000 n \n".format(offset))
        }
        return text.toString()
    }

    private fun objectStream(numbers: List<Int>): ByteArray {
        val header = StringBuilder()
        val objects = ByteArrayOutputStream()
        for (number in numbers) {
            header.append("$number ${objects.size()} ")
            objects.write(bodies.getValue(number))
            objects.write(' '.code)
        }
        val data = latin1(header.toString()) + objects.toByteArray()
        val first = header.length
        return streamBody("/Type /ObjStm /N ${numbers.size} /First $first /Filter /FlateDecode", deflate(data))
    }

    // Rows of type, 4-byte offset and 2-byte index, each with the PNG Up filter, then Flate.
    private fun xrefStream(rows: Map<Int, ByteArray>,
                           trailerEntries: String): ByteArray {
        val sorted = rows.toSortedMap()
        val index = sorted.keys.joinToString(" ") { "$it 1" }
        val predicted = ByteArrayOutputStream()
        var previous = ByteArray(ROW_LENGTH)
        for (row in sorted.values) {
            predicted.write(PNG_UP)
            for (column in 0 until ROW_LENGTH) {
                predicted.write((row[column] - previous[column]) and 0xFF)
            }
            previous = row
        }
        val entries = "/Type /XRef /W [1 $OFFSET_WIDTH $INDEX_WIDTH] /Index [$index] /Filter /FlateDecode " +
                      "/DecodeParms << /Predictor 12 /Columns $ROW_LENGTH >> $trailerEntries"
        return streamBody(entries, deflate(predicted.toByteArray()))
    }

    private fun inUseRow(offset: Long): ByteArray = row(1, offset, 0)

    private fun compressedRow(streamNumber: Int,
                              index: Int): ByteArray = row(2, streamNumber.toLong(), index)

    private fun row(type: Int,
                    second: Long,
                    third: Int): ByteArray {
        return byteArrayOf(type.toByte(),
                           (second shr 24).toByte(),
                           (second shr 16).toByte(),
                           (second shr 8).toByte(),
                           second.toByte(),
                           (third shr 8).toByte(),
                           third.toByte())
    }

    private fun streamBody(entries: String,
                           data: ByteArray): ByteArray {
        return latin1("<< $entries /Length ${data.size} >>\nstream\n") + data + latin1("\nendstream")
    }

    private fun rootNumber(trailer: String): Int? = Regex("/Root (\\d+) 0 R").find(trailer)?.groupValues?.get(1)?.toInt()

    private fun startXrefOf(file: ByteArray): Long {
        val text = String(file, Charsets.ISO_8859_1)
        val keyword = text.lastIndexOf("startxref")
        return text.substring(keyword + 9).trim().lineSequence().first().trim().toLong()
    }

    // endregion Methods
}
