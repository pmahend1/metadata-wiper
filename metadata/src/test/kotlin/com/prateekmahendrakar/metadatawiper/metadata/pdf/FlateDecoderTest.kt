package com.prateekmahendrakar.metadatawiper.metadata.pdf

import com.prateekmahendrakar.metadatawiper.metadata.MalformedFileException
import com.prateekmahendrakar.metadatawiper.metadata.UnsupportedFileException
import com.prateekmahendrakar.metadatawiper.metadata.pdf.PdfTestBytes.deflate
import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertThrows
import org.junit.Test
import java.io.ByteArrayOutputStream
import java.util.zip.Deflater
import java.util.zip.DeflaterOutputStream
import kotlin.math.abs
import kotlin.random.Random

class FlateDecoderTest {

    // region Methods

    @Test
    fun inflatesZlibAndBareDeflateStreams() {
        val data = Random(7).nextBytes(5000)
        assertArrayEquals(data, FlateDecoder.decode(deflate(data)))
        assertArrayEquals(data, FlateDecoder.decode(rawDeflate(data)))
    }

    @Test
    fun keepsWhatWasInflatedBeforeAStreamWasCut() {
        val data = ByteArray(100_000) { (it % 251).toByte() }
        val compressed = deflate(data)
        val decoded = FlateDecoder.decode(compressed.copyOf(compressed.size / 2))
        assertArrayEquals(data.copyOf(decoded.size), decoded)
    }

    @Test
    fun undoesEachPngPredictor() {
        val columns = 6
        val rows = List(5) { row -> ByteArray(columns) { ((row * 37 + it * 11) % 256).toByte() } }
        for (filter in 0..4) {
            val encoded = ByteArrayOutputStream()
            var previous = ByteArray(columns)
            for (row in rows) {
                encoded.write(filter)
                encoded.write(pngEncode(filter, row, previous, bytesPerPixel = 2))
                previous = row
            }
            val parameters = dictionary("Predictor" to "12", "Columns" to "3", "Colors" to "2")
            val decoded = FlateDecoder.decode(deflate(encoded.toByteArray()), parameters)
            assertArrayEquals("PNG filter $filter", rows.reduce { a, b -> a + b }, decoded)
        }
    }

    @Test
    fun undoesThePaethPredictorOnNoise() {
        val random = Random(11)
        val rows = List(40) { random.nextBytes(16) }
        val encoded = ByteArrayOutputStream()
        var previous = ByteArray(16)
        for (row in rows) {
            encoded.write(4)
            encoded.write(pngEncode(4, row, previous, bytesPerPixel = 1))
            previous = row
        }
        val decoded = FlateDecoder.decode(deflate(encoded.toByteArray()), dictionary("Predictor" to "15", "Columns" to "16"))
        assertArrayEquals(rows.reduce { a, b -> a + b }, decoded)
    }

    // A parameter that isn't a whole number is left at its default.
    @Test
    fun ignoresParametersThatArentWholeNumbers() {
        val data = ByteArray(10) { it.toByte() }
        val parameters = PdfDictionary(mapOf(PdfName.of("Predictor") to PdfName.of("None"), PdfName.of("Columns") to PdfNumber("1.5")))
        assertArrayEquals(data, FlateDecoder.decode(deflate(data), parameters))
    }

    @Test
    fun rejectsPredictorsItDoesntKnowAndParametersOutOfRange() {
        val cases = listOf(listOf("Predictor" to "5"),
                           listOf("Predictor" to "12", "Colors" to "0"),
                           listOf("Predictor" to "12", "Colors" to "33"),
                           listOf("Predictor" to "12", "BitsPerComponent" to "3"),
                           listOf("Predictor" to "12", "Columns" to "0"),
                           listOf("Predictor" to "12", "Columns" to "99999999999"),
                           listOf("Predictor" to "12", "Columns" to (FlateDecoder.MAX_OUTPUT_SIZE + 1).toString()),
                           listOf("Predictor" to "12", "Colors" to "32", "BitsPerComponent" to "16", "Columns" to FlateDecoder.MAX_OUTPUT_SIZE.toString()))
        for (parameters in cases) {
            assertThrows(parameters.toString(), MalformedFileException::class.java) {
                FlateDecoder.decode(deflate(ByteArray(10)), dictionary(*parameters.toTypedArray()))
            }
        }
    }

    // A zlib stream that needs a preset dictionary can't be inflated, so it's read as cut off before its first byte.
    @Test
    fun readsNothingFromAStreamThatNeedsADictionary() {
        val output = ByteArrayOutputStream()
        val deflater = Deflater().apply { setDictionary("dictionary".toByteArray()) }
        DeflaterOutputStream(output, deflater).use { it.write("dictionary dictionary".toByteArray()) }
        assertArrayEquals(ByteArray(0), FlateDecoder.decode(output.toByteArray()))
    }

    @Test
    fun refusesTheTiffPredictor() {
        assertThrows(UnsupportedFileException::class.java) {
            FlateDecoder.decode(deflate(ByteArray(10)), dictionary("Predictor" to "2"))
        }
    }

    // 100 MB of zeros compresses to about 100 KB: past the 64 MB cap.
    @Test
    fun rejectsADecompressionBomb() {
        assertThrows(MalformedFileException::class.java) { FlateDecoder.decode(zeros(100 * 1024 * 1024)) }
    }

    // Deflate's best case is about 1,030:1, so a stream of zeros past the floor trips the ratio limit.
    @Test
    fun rejectsExpansionPastTheRatio() {
        assertThrows(MalformedFileException::class.java) { FlateDecoder.decode(zeros(10 * 1024 * 1024)) }
    }

    @Test
    fun rejectsGarbage() {
        assertThrows(MalformedFileException::class.java) { FlateDecoder.decode(byteArrayOf(0x78, 0x9C.toByte(), -1, -1, -1, -1)) }
    }

    private fun zeros(size: Int): ByteArray {
        val output = ByteArrayOutputStream()
        DeflaterOutputStream(output, Deflater(Deflater.BEST_COMPRESSION)).use {
            val chunk = ByteArray(1024 * 1024)
            repeat(size / chunk.size) { _ -> it.write(chunk) }
        }
        return output.toByteArray()
    }

    private fun rawDeflate(data: ByteArray): ByteArray {
        val output = ByteArrayOutputStream()
        DeflaterOutputStream(output, Deflater(Deflater.DEFAULT_COMPRESSION, true)).use { it.write(data) }
        return output.toByteArray()
    }

    private fun pngEncode(filter: Int,
                          row: ByteArray,
                          previous: ByteArray,
                          bytesPerPixel: Int): ByteArray {
        return ByteArray(row.size) {
            val raw = row[it].toInt() and 0xFF
            val left = if (it >= bytesPerPixel) row[it - bytesPerPixel].toInt() and 0xFF else 0
            val up = previous[it].toInt() and 0xFF
            val upLeft = if (it >= bytesPerPixel) previous[it - bytesPerPixel].toInt() and 0xFF else 0
            val predicted = when (filter) {
                1 -> left
                2 -> up
                3 -> (left + up) / 2
                4 -> paeth(left, up, upLeft)
                else -> 0
            }
            (raw - predicted).toByte()
        }
    }

    private fun paeth(left: Int,
                      up: Int,
                      upLeft: Int): Int {
        val estimate = left + up - upLeft
        val toLeft = abs(estimate - left)
        val toUp = abs(estimate - up)
        val toUpLeft = abs(estimate - upLeft)
        return if (toLeft <= toUp && toLeft <= toUpLeft) left else if (toUp <= toUpLeft) up else upLeft
    }

    private fun dictionary(vararg entries: Pair<String, String>): PdfDictionary {
        return PdfDictionary(entries.associate { PdfName.of(it.first) to PdfNumber(it.second) })
    }

    // endregion Methods
}
