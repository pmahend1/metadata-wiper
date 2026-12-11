package com.prateekmahendrakar.metadatawiper.metadata.pdf

import com.prateekmahendrakar.metadatawiper.metadata.MalformedFileException
import com.prateekmahendrakar.metadatawiper.metadata.StripOptions
import com.prateekmahendrakar.metadatawiper.metadata.io.FileSpan
import com.prateekmahendrakar.metadatawiper.metadata.jpeg.JpegHandler
import java.io.ByteArrayOutputStream
import java.io.OutputStream
import java.util.Locale
import java.util.zip.Deflater
import java.util.zip.DeflaterOutputStream

/*
 * Writes a plan as a new file (plans §3.3): the header and a binary marker, the objects
 * numbered 1…n with generation 0, and one cross-reference section. Objects are read from the
 * input again as they're written rather than held since planning, so memory doesn't grow with
 * the document, and stream bytes are copied straight from the input. When the input used
 * object streams, plain objects go into new ones with a cross-reference stream; otherwise a classic
 * table. /ID is the MD5 of everything before the cross-reference (PdfDocumentId).
 */
class PdfWriter(private val document: PdfDocument,
                private val plan: PdfStripPlan,
                options: StripOptions) {

    // region State

    private val objectWriter = PdfObjectWriter(plan::newNumberOf)
    private val jpegHandler = JpegHandler()

    // Viewers ignore EXIF orientation in PDF images, so writing it back would change nothing.
    private val jpegOptions = StripOptions(keepColorProfile = options.keepColorProfile,
                                           keepOrientation = false,
                                           keepMediaInfo = false)

    private val jpegLengthValues = HashMap<Int, Long>()

    // For each written number: its offset when plain, or its object stream's number and its index there.
    private val offsets = LongArray(plan.objectCount + 1)
    private val containers = IntArray(plan.objectCount + 1)
    private val indexes = IntArray(plan.objectCount + 1)
    private val objectStreamOffsets = mutableListOf<Long>()

    private var uncheckedImageCount = 0

    private companion object {
        const val FIRST_OBJECT_STREAM_VERSION = "1.5"
        const val FREE_GENERATION = 65_535
        const val TYPE_FREE = 0
        const val TYPE_IN_USE = 1
        const val TYPE_COMPRESSED = 2
        const val GENERATION_WIDTH = 2

        // "%âãÏÓ": bytes over 127 tell transfer tools the file is binary.
        private val binaryMarker = byteArrayOf('%'.code.toByte(), 0xE2.toByte(), 0xE3.toByte(), 0xCF.toByte(), 0xD3.toByte(), '\n'.code.toByte())
    }

    // endregion State

    // region Methods

    // Returns how many JPEG images couldn't be cleaned in full, so their metadata wasn't all checked.
    fun write(output: OutputStream): Int {
        val out = PdfOutput(output)
        val useObjectStreams = plan.usesObjectStreams
        val version = if (useObjectStreams && plan.version < FIRST_OBJECT_STREAM_VERSION) FIRST_OBJECT_STREAM_VERSION else plan.version
        out.writeText("%PDF-$version\n")
        out.write(binaryMarker)

        var nextNumber = plan.objectCount + 1
        var batch: PdfObjectStreamBatch? = null
        for (number in 1..plan.objectCount) {
            val value = valueOf(number)
            val isStream = value is PdfStream || plan.sources[number] == PdfStripPlan.MINIMAL_XMP_SOURCE
            if (isStream || useObjectStreams == false) {
                offsets[number] = out.position
                writeIndirect(out, number, value)
                continue
            }
            val current = batch ?: PdfObjectStreamBatch(nextNumber++).also { batch = it }
            containers[number] = current.number
            indexes[number] = current.add(number, objectWriter.toBytes(value))
            if (current.isFull) {
                objectStreamOffsets += out.position
                current.write(out)
                batch = null
            }
        }
        batch?.let {
            objectStreamOffsets += out.position
            it.write(out)
        }

        val xrefOffset = out.position
        val id = hex(out.finishBody())
        val rootNumber = plan.newNumbers[(document.trailer["Root"] as PdfReference).number]
        val trailerEntries = "/Root $rootNumber 0 R /ID [<$id> <$id>]"
        if (useObjectStreams) {
            writeXrefStream(out, nextNumber, xrefOffset, trailerEntries)
        } else {
            writeXrefTable(out, xrefOffset, trailerEntries)
        }
        out.flush()
        return uncheckedImageCount
    }

    private fun valueOf(number: Int): PdfObject {
        return when (val source = plan.sources[number]) {
            PdfStripPlan.MINIMAL_XMP_SOURCE -> PdfNull
            PdfStripPlan.JPEG_LENGTH_SOURCE -> PdfNumber(jpegLengthValues.getValue(number).toString())
            else -> plan.cleaner.clean(source, document.resolve(PdfReference(source, 0)) ?: PdfNull)
        }
    }

    private fun writeIndirect(out: PdfOutput,
                              number: Int,
                              value: PdfObject) {
        out.writeText("$number 0 obj\n")
        when {
            plan.sources[number] == PdfStripPlan.MINIMAL_XMP_SOURCE -> writeMinimalXmp(out)
            value is PdfStream -> writeStream(out, number, value)
            else -> out.write(objectWriter.toBytes(value))
        }
        out.writeText("\nendobj\n")
    }

    private fun writeMinimalXmp(out: PdfOutput) {
        val packet = checkNotNull(plan.minimalXmp)
        out.writeText("<< /Type /Metadata /Subtype /XML /Length ${packet.size} >>\nstream\n")
        out.write(packet)
        out.writeText("\nendstream")
    }

    private fun writeStream(out: PdfOutput,
                            number: Int,
                            stream: PdfStream) {
        val lengthNumber = plan.jpegLengths[number]
        if (lengthNumber == null) {
            out.write(objectWriter.streamDictionary(stream.dictionary, stream.data.length.toString()))
            out.writeText("\nstream\n")
            document.input.copyTo(out, stream.data)
        } else {
            out.write(objectWriter.streamDictionary(stream.dictionary, "$lengthNumber 0 R"))
            out.writeText("\nstream\n")
            val start = out.position
            writeJpeg(out, stream.data)
            jpegLengthValues[lengthNumber] = out.position - start
        }
        out.writeText("\nendstream")
    }

    /*
     * The whole JPEG is parsed before JpegHandler writes a byte, so a failure leaves nothing
     * to undo. One whose image data doesn't parse to its end (cut short) still has its headers
     * cleaned; one whose headers don't parse is copied as it is, as PdfMetadataReader can't
     * read it either.
     */
    private fun writeJpeg(out: PdfOutput,
                          data: FileSpan) {
        try {
            jpegHandler.strip(document.input.slice(data), out, jpegOptions)
            return
        } catch (_: MalformedFileException) {
        }
        uncheckedImageCount++
        try {
            jpegHandler.stripHeaders(document.input.slice(data), out, jpegOptions)
        } catch (_: MalformedFileException) {
            document.input.copyTo(out, data)
        }
    }

    private fun writeXrefTable(out: PdfOutput,
                               xrefOffset: Long,
                               trailerEntries: String) {
        val size = plan.objectCount + 1
        val table = StringBuilder("xref\n0 $size\n")
        table.append(String.format(Locale.ROOT, "%010d %05d f \n", 0, FREE_GENERATION))
        for (number in 1..plan.objectCount) {
            table.append(String.format(Locale.ROOT, "%010d 00000 n \n", offsets[number]))
        }
        table.append("trailer\n<< /Size $size $trailerEntries >>\nstartxref\n$xrefOffset\n%%EOF\n")
        out.writeText(table.toString())
    }

    // [xrefNumber] follows the object streams; the stream lists itself too.
    private fun writeXrefStream(out: PdfOutput,
                                xrefNumber: Int,
                                xrefOffset: Long,
                                trailerEntries: String) {
        val size = xrefNumber + 1
        val firstStreamNumber = plan.objectCount + 1
        val middleWidth = bytesFor(maxOf(xrefOffset, size.toLong()))
        val rowLength = 1 + middleWidth + GENERATION_WIDTH
        val rows = ByteArray(size * rowLength)
        fun putRow(number: Int,
                   type: Int,
                   second: Long,
                   third: Int) {
            val start = number * rowLength
            rows[start] = type.toByte()
            for (index in 0 until middleWidth) {
                rows[start + 1 + index] = (second shr (8 * (middleWidth - 1 - index))).toByte()
            }
            rows[start + 1 + middleWidth] = (third shr 8).toByte()
            rows[start + 2 + middleWidth] = third.toByte()
        }

        putRow(0, TYPE_FREE, 0, FREE_GENERATION)
        for (number in 1..plan.objectCount) {
            if (containers[number] == 0) {
                putRow(number, TYPE_IN_USE, offsets[number], 0)
            } else {
                putRow(number, TYPE_COMPRESSED, containers[number].toLong(), indexes[number])
            }
        }
        objectStreamOffsets.forEachIndexed { index, offset -> putRow(firstStreamNumber + index, TYPE_IN_USE, offset, 0) }
        putRow(xrefNumber, TYPE_IN_USE, xrefOffset, 0)

        val compressed = ByteArrayOutputStream()
        val deflater = Deflater(Deflater.DEFAULT_COMPRESSION)
        try {
            DeflaterOutputStream(compressed, deflater).use { it.write(rows) }
        } finally {
            deflater.end()
        }
        out.writeText("$xrefNumber 0 obj\n<< /Type /XRef /Size $size /W [1 $middleWidth $GENERATION_WIDTH] $trailerEntries " +
                      "/Filter /FlateDecode /Length ${compressed.size()} >>\nstream\n")
        compressed.writeTo(out)
        out.writeText("\nendstream\nendobj\nstartxref\n$xrefOffset\n%%EOF\n")
    }

    private fun bytesFor(value: Long): Int {
        var width = 1
        while (width < 8 && value ushr (8 * width) != 0L) {
            width++
        }
        return width
    }

    private fun hex(bytes: ByteArray): String = bytes.joinToString("") { String.format(Locale.ROOT, "%02X", it.toInt() and 0xFF) }

    // endregion Methods
}
