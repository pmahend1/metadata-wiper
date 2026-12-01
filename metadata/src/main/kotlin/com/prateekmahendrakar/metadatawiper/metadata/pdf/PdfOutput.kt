package com.prateekmahendrakar.metadatawiper.metadata.pdf

import java.io.OutputStream

// Counts what's written, for cross-reference offsets, and hashes it until the body ends, for /ID.
class PdfOutput(private val output: OutputStream) : OutputStream() {

    // region State

    private val digest = PdfDocumentId.newDigest()
    private var hashing = true

    var position = 0L
        private set

    // endregion State

    // region Methods

    override fun write(byte: Int) {
        output.write(byte)
        if (hashing) {
            digest.update(byte.toByte())
        }
        position++
    }

    override fun write(bytes: ByteArray,
                       offset: Int,
                       length: Int) {
        output.write(bytes, offset, length)
        if (hashing) {
            digest.update(bytes, offset, length)
        }
        position += length
    }

    override fun flush() = output.flush()

    fun writeText(text: String) = write(text.toByteArray(Charsets.ISO_8859_1))

    // The MD5 of everything written so far. Nothing written after this is hashed.
    fun finishBody(): ByteArray {
        hashing = false
        return digest.digest()
    }

    // endregion Methods
}
