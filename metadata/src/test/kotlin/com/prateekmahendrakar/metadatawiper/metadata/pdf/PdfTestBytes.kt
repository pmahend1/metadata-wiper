package com.prateekmahendrakar.metadatawiper.metadata.pdf

import java.io.ByteArrayOutputStream
import java.util.zip.DeflaterOutputStream

object PdfTestBytes {

    // region Methods

    fun latin1(text: String): ByteArray = text.toByteArray(Charsets.ISO_8859_1)

    fun deflate(data: ByteArray): ByteArray {
        val output = ByteArrayOutputStream()
        DeflaterOutputStream(output).use { it.write(data) }
        return output.toByteArray()
    }

    fun contains(haystack: ByteArray,
                 needle: String): Boolean = String(haystack, Charsets.ISO_8859_1).contains(needle)

    // endregion Methods
}
