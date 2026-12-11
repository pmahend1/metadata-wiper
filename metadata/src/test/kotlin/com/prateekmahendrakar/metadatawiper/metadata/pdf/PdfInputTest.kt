package com.prateekmahendrakar.metadatawiper.metadata.pdf

import com.prateekmahendrakar.metadatawiper.metadata.MalformedFileException
import com.prateekmahendrakar.metadatawiper.metadata.io.ByteArrayChannel
import com.prateekmahendrakar.metadatawiper.metadata.io.FileSpan
import com.prateekmahendrakar.metadatawiper.metadata.io.ShortChannel
import com.prateekmahendrakar.metadatawiper.metadata.pdf.PdfTestBytes.latin1
import org.junit.Assert.assertEquals
import org.junit.Assert.assertThrows
import org.junit.Test
import java.io.ByteArrayOutputStream

class PdfInputTest {

    // region State

    private val pattern = latin1("endstream")

    // endregion State

    // region Methods

    // Matches straddling the window's end and a 1 MB scan chunk's end must both be found.
    @Test
    fun findsMatchesAcrossWindowAndChunkBoundaries() {
        val atWindowEdge = PdfInput.WINDOW_SIZE - 4L
        val atChunkEdge = 1024L * 1024 + PdfInput.WINDOW_SIZE - 3
        val input = PdfInput(ByteArrayChannel(withPatternsAt(3 * 1024 * 1024, atWindowEdge, atChunkEdge)))

        assertEquals(atWindowEdge, input.indexOf(pattern, 0))
        assertEquals(atChunkEdge, input.indexOf(pattern, atWindowEdge + 1))
        assertEquals(-1L, input.indexOf(pattern, atChunkEdge + 1))

        val all = mutableListOf<Long>()
        input.scan(pattern, 0) {
            all += it
            true
        }
        assertEquals(listOf(atWindowEdge, atChunkEdge), all)
    }

    @Test
    fun readsBackwardsAndForwardsThroughTheWindow() {
        val bytes = ByteArray(200_000) { (it % 251).toByte() }
        val input = PdfInput(ByteArrayChannel(bytes))
        for (offset in listOf(199_999L, 0L, 150_000L, 70_000L, 69_999L)) {
            assertEquals(bytes[offset.toInt()].toInt() and 0xFF, input.byteAt(offset))
        }
        assertEquals(-1, input.byteAt(200_000))
        assertEquals(-1, input.byteAt(-1))
    }

    @Test
    fun findsTheLastMatchInARange() {
        val input = PdfInput(ByteArrayChannel(withPatternsAt(5000, 100, 3000)))
        assertEquals(3000L, input.lastIndexOf(pattern, 0, 5000))
        assertEquals(100L, input.lastIndexOf(pattern, 0, 3000))
        assertEquals(-1L, input.lastIndexOf(pattern, 101, 3000))
    }

    // A file that shrinks while it's read fails cleanly wherever the read lands, as do reads outside it.
    @Test
    fun failsCleanlyWhenTheFileIsShorterThanItsSize() {
        val input = PdfInput(ShortChannel(ByteArray(100), 200))
        val reads = listOf<() -> Unit>({ input.byteAt(150) },
                                       { input.readBytes(50, 100) },
                                       { input.readBytes(-1, 1) },
                                       { input.copyTo(ByteArrayOutputStream(), FileSpan(50, 150)) },
                                       { input.copyTo(ByteArrayOutputStream(), FileSpan(0, 300)) },
                                       { input.scan(pattern, 0) { true } })
        for ([index, read] in reads.withIndex()) {
            assertThrows("read $index", MalformedFileException::class.java) { read() }
        }
    }

    private fun withPatternsAt(size: Int,
                               vararg offsets: Long): ByteArray {
        val bytes = ByteArray(size) { ' '.code.toByte() }
        for (offset in offsets) {
            pattern.copyInto(bytes, offset.toInt())
        }
        return bytes
    }

    // endregion Methods
}
