package com.prateekmahendrakar.metadatawiper.metadata.pdf

import java.io.ByteArrayOutputStream
import java.util.zip.Deflater
import java.util.zip.DeflaterOutputStream

// Up to MAX_OBJECTS serialized objects, written together as one Flate-compressed `/Type /ObjStm` numbered [number].
class PdfObjectStreamBatch(val number: Int) {

    // region State

    private val header = StringBuilder()
    private val bodies = ByteArrayOutputStream()
    private var count = 0

    companion object {
        const val MAX_OBJECTS = 100
    }

    val isFull: Boolean
        get() = count >= MAX_OBJECTS

    val isEmpty: Boolean
        get() = count == 0

    // endregion State

    // region Methods

    // Returns the object's index in the stream, for its cross-reference entry.
    fun add(objectNumber: Int,
            body: ByteArray): Int {
        header.append(objectNumber).append(' ').append(bodies.size()).append(' ')
        bodies.write(body)
        bodies.write('\n'.code)
        return count++
    }

    fun write(output: PdfOutput) {
        val headerBytes = header.toString().toByteArray(Charsets.US_ASCII)
        val compressed = ByteArrayOutputStream()
        val deflater = Deflater(Deflater.DEFAULT_COMPRESSION)
        try {
            DeflaterOutputStream(compressed, deflater).use {
                it.write(headerBytes)
                bodies.writeTo(it)
            }
        } finally {
            deflater.end()
        }
        output.writeText("$number 0 obj\n<< /Type /ObjStm /N $count /First ${headerBytes.size} " +
                         "/Filter /FlateDecode /Length ${compressed.size()} >>\nstream\n")
        compressed.writeTo(output)
        output.writeText("\nendstream\nendobj\n")
    }

    // endregion Methods
}
