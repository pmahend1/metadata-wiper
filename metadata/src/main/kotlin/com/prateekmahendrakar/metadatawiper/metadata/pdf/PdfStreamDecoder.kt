package com.prateekmahendrakar.metadatawiper.metadata.pdf

import com.prateekmahendrakar.metadatawiper.metadata.MalformedFileException
import com.prateekmahendrakar.metadatawiper.metadata.UnsupportedFileException
import com.prateekmahendrakar.metadatawiper.metadata.UnsupportedReason

// Decodes a structural stream (cross-reference, object stream, XMP), which may only be stored as it is or Flate-compressed.
object PdfStreamDecoder {

    // region Methods

    fun decode(input: PdfInput,
               stream: PdfStream,
               resolve: (PdfObject?) -> PdfObject? = { it }): ByteArray {
        if (stream.data.length > FlateDecoder.MAX_OUTPUT_SIZE) {
            throw MalformedFileException("Structural stream at ${stream.data.start} is ${stream.data.length} bytes")
        }
        val bytes = input.readBytes(stream.data.start, stream.data.length.toInt())
        val filters = asList(resolve(stream.dictionary["Filter"]), resolve).map {
            (it as? PdfName)?.value ?: throw MalformedFileException("Stream filter isn't a name")
        }
        val parameters = asList(resolve(stream.dictionary["DecodeParms"]), resolve)
        return when {
            filters.isEmpty() -> bytes
            filters == listOf("FlateDecode") || filters == listOf("Fl") -> {
                FlateDecoder.decode(bytes, resolve(parameters.firstOrNull()) as? PdfDictionary)
            }
            else -> throw UnsupportedFileException(UnsupportedReason.NotYetSupported,
                                                   "Structural stream uses ${filters.joinToString()}")
        }
    }

    // /Filter and /DecodeParms hold either one value or an array of them.
    private fun asList(value: PdfObject?,
                       resolve: (PdfObject?) -> PdfObject?): List<PdfObject> {
        return when (value) {
            null, PdfNull -> emptyList()
            is PdfArray -> value.items.mapNotNull { resolve(it) }
            else -> listOf(value)
        }
    }

    // endregion Methods
}
