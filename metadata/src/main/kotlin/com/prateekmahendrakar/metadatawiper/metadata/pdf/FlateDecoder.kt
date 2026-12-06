package com.prateekmahendrakar.metadatawiper.metadata.pdf

import com.prateekmahendrakar.metadatawiper.metadata.MalformedFileException
import com.prateekmahendrakar.metadatawiper.metadata.UnsupportedFileException
import com.prateekmahendrakar.metadatawiper.metadata.UnsupportedReason
import java.io.ByteArrayOutputStream
import java.util.zip.DataFormatException
import java.util.zip.Inflater
import kotlin.math.abs

/*
 * Inflates the small structural streams the reader needs: cross-reference streams, object
 * streams and XMP. Output is capped at MAX_OUTPUT_SIZE and at MAX_EXPANSION times the input,
 * so a decompression bomb fails as malformed instead of exhausting memory. Page content and
 * images are never decoded.
 */
object FlateDecoder {

    // region State

    const val MAX_OUTPUT_SIZE = 64 * 1024 * 1024
    const val MAX_EXPANSION = 1000

    // A floor for tiny streams, which legitimately expand by more than MAX_EXPANSION.
    private const val MIN_OUTPUT_ALLOWANCE = 64 * 1024

    private const val BUFFER_SIZE = 64 * 1024
    private const val NO_PREDICTION = 1
    private const val TIFF_PREDICTOR = 2
    private const val FIRST_PNG_PREDICTOR = 10

    private const val PNG_NONE = 0
    private const val PNG_SUB = 1
    private const val PNG_UP = 2
    private const val PNG_AVERAGE = 3
    private const val PNG_PAETH = 4

    // endregion State

    // region Methods

    fun decode(compressed: ByteArray,
               parameters: PdfDictionary? = null): ByteArray {
        val limit = minOf(MAX_OUTPUT_SIZE.toLong(), maxOf(MIN_OUTPUT_ALLOWANCE.toLong(), compressed.size.toLong() * MAX_EXPANSION))
        val inflated = try {
            inflate(compressed, limit.toInt(), raw = false)
        } catch (_: DataFormatException) {
            // Some writers leave out the zlib header and write a bare deflate stream.
            try {
                inflate(compressed, limit.toInt(), raw = true)
            } catch (exception: DataFormatException) {
                throw MalformedFileException("Flate stream is damaged: ${exception.message}")
            }
        }
        return unpredict(inflated, parameters)
    }

    /*
     * A stream cut short (common in damaged files) gives what was inflated before the cut, as
     * readers do; the caller's own size checks catch anything that doesn't add up.
     */
    private fun inflate(compressed: ByteArray,
                        limit: Int,
                        raw: Boolean): ByteArray {
        val inflater = Inflater(raw)
        try {
            inflater.setInput(compressed)
            val output = ByteArrayOutputStream()
            val buffer = ByteArray(BUFFER_SIZE)
            while (inflater.finished() == false) {
                val count = inflater.inflate(buffer)
                if (count == 0 && (inflater.needsInput() || inflater.needsDictionary())) {
                    break
                }
                output.write(buffer, 0, count)
                if (output.size() > limit) {
                    throw MalformedFileException("Flate stream expands past $limit bytes")
                }
            }
            return output.toByteArray()
        } finally {
            inflater.end()
        }
    }

    private fun unpredict(data: ByteArray,
                          parameters: PdfDictionary?): ByteArray {
        val predictor = integer(parameters, "Predictor", NO_PREDICTION)
        if (predictor == NO_PREDICTION) {
            return data
        }
        if (predictor == TIFF_PREDICTOR) {
            throw UnsupportedFileException(UnsupportedReason.NotYetSupported, "TIFF predictor in a structural stream")
        }
        if (predictor < FIRST_PNG_PREDICTOR) {
            throw MalformedFileException("Unknown predictor $predictor")
        }

        val colors = integer(parameters, "Colors", 1)
        val bitsPerComponent = integer(parameters, "BitsPerComponent", 8)
        val columns = integer(parameters, "Columns", 1)
        if (colors !in 1..32 || bitsPerComponent !in setOf(1, 2, 4, 8, 16) || columns !in 1..MAX_OUTPUT_SIZE) {
            throw MalformedFileException("Predictor parameters are out of range")
        }
        val bitsPerPixel = colors.toLong() * bitsPerComponent
        val bytesPerPixel = ((bitsPerPixel + 7) / 8).toInt()
        val rowLength = (bitsPerPixel * columns + 7) / 8
        if (rowLength > MAX_OUTPUT_SIZE) {
            throw MalformedFileException("Predictor rows are $rowLength bytes long")
        }
        return unpredictPng(data, rowLength.toInt(), bytesPerPixel)
    }

    // Each row starts with its own filter type byte, whatever the predictor value says; a partial last row is dropped.
    private fun unpredictPng(data: ByteArray,
                             rowLength: Int,
                             bytesPerPixel: Int): ByteArray {
        val rowCount = data.size / (rowLength + 1)
        val output = ByteArray(rowCount * rowLength)
        for (row in 0 until rowCount) {
            val source = row * (rowLength + 1)
            val target = row * rowLength
            val filter = data[source].toInt() and 0xFF
            for (column in 0 until rowLength) {
                val raw = data[source + 1 + column].toInt() and 0xFF
                val left = if (column >= bytesPerPixel) output[target + column - bytesPerPixel].toInt() and 0xFF else 0
                val up = if (row > 0) output[target - rowLength + column].toInt() and 0xFF else 0
                val upLeft = if (row > 0 && column >= bytesPerPixel) output[target - rowLength + column - bytesPerPixel].toInt() and 0xFF else 0
                val predicted = when (filter) {
                    PNG_NONE -> 0
                    PNG_SUB -> left
                    PNG_UP -> up
                    PNG_AVERAGE -> (left + up) / 2
                    PNG_PAETH -> paeth(left, up, upLeft)
                    else -> throw MalformedFileException("Unknown PNG filter type $filter")
                }
                output[target + column] = (raw + predicted).toByte()
            }
        }
        return output
    }

    private fun paeth(left: Int,
                      up: Int,
                      upLeft: Int): Int {
        val estimate = left + up - upLeft
        val toLeft = abs(estimate - left)
        val toUp = abs(estimate - up)
        val toUpLeft = abs(estimate - upLeft)
        return when {
            toLeft <= toUp && toLeft <= toUpLeft -> left
            toUp <= toUpLeft -> up
            else -> upLeft
        }
    }

    private fun integer(parameters: PdfDictionary?,
                        key: String,
                        default: Int): Int {
        val value = (parameters?.get(key) as? PdfNumber)?.toLongOrNull() ?: return default
        return if (value in Int.MIN_VALUE..Int.MAX_VALUE) value.toInt() else -1
    }

    // endregion Methods
}
