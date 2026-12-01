package com.prateekmahendrakar.metadatawiper.metadata.pdf

import java.io.ByteArrayOutputStream
import java.util.zip.DataFormatException
import java.util.zip.DeflaterOutputStream
import java.util.zip.Inflater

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

    // The file followed by every stream in it that inflates, so a search also sees inside object streams and XMP.
    fun withInflatedStreams(file: ByteArray): ByteArray {
        val output = ByteArrayOutputStream()
        output.write(file)
        val text = String(file, Charsets.ISO_8859_1)
        var keyword = text.indexOf("stream")
        while (keyword >= 0) {
            var start = keyword + "stream".length
            if (text.startsWith("\r\n", start)) {
                start += 2
            } else if (text.startsWith("\n", start)) {
                start += 1
            }
            val end = text.indexOf("endstream", start)
            if (end < 0) {
                break
            }
            inflate(file.copyOfRange(start, end))?.let { output.write(it) }
            keyword = text.indexOf("stream", end + "endstream".length)
        }
        return output.toByteArray()
    }

    private fun inflate(data: ByteArray): ByteArray? {
        val inflater = Inflater()
        try {
            inflater.setInput(data)
            val output = ByteArrayOutputStream()
            val buffer = ByteArray(64 * 1024)
            while (inflater.finished() == false) {
                val count = inflater.inflate(buffer)
                if (count == 0 && (inflater.needsInput() || inflater.needsDictionary())) {
                    break
                }
                output.write(buffer, 0, count)
            }
            return if (output.size() > 0) output.toByteArray() else null
        } catch (_: DataFormatException) {
            return null
        } finally {
            inflater.end()
        }
    }

    // endregion Methods
}
