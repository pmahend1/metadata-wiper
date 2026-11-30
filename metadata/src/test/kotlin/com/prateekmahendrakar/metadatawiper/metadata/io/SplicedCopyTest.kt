package com.prateekmahendrakar.metadatawiper.metadata.io

import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Assert.assertThrows
import org.junit.Test
import java.io.ByteArrayOutputStream

class SplicedCopyTest {

    private val input = ByteArray(20) { (it + 1).toByte() }

    @Test
    fun cutsReplacesAndInserts() {
        val splices = listOf(Splice(FileSpan(0, 3)),
                             Splice(FileSpan(5, 6), byteArrayOf(0x41, 0x42, 0x43)),
                             Splice(FileSpan(10, 10), byteArrayOf(0x5A)),
                             Splice(FileSpan(15, 20)))
        val expected = input.copyOfRange(3, 5) + byteArrayOf(0x41, 0x42, 0x43) + input.copyOfRange(6, 10) + byteArrayOf(0x5A) + input.copyOfRange(10, 15)

        assertArrayEquals(expected, copy(splices))
        assertEquals(expected.size.toLong(), SplicedCopy.outputLength(input.size.toLong(), splices))
    }

    @Test
    fun copiesUnchangedWithoutSplices() {
        assertArrayEquals(input, copy(emptyList()))
    }

    @Test
    fun acceptsTouchingSplices() {
        val splices = listOf(Splice(FileSpan(2, 4)), Splice(FileSpan(4, 6), byteArrayOf(0x00)))
        assertArrayEquals(input.copyOf(2) + byteArrayOf(0x00) + input.copyOfRange(6, 20), copy(splices))
    }

    @Test
    fun rejectsUnsortedOverlappingOrOutOfRangeSplices() {
        val cases = mapOf("unsorted" to listOf(Splice(FileSpan(8, 10)), Splice(FileSpan(2, 4))),
                          "overlapping" to listOf(Splice(FileSpan(2, 6)), Splice(FileSpan(5, 8))),
                          "past the end" to listOf(Splice(FileSpan(18, 21))),
                          "inverted" to listOf(Splice(FileSpan(6, 4))))
        for ((name, splices) in cases) {
            assertThrows(name, IllegalArgumentException::class.java) { copy(splices) }
            assertThrows(name, IllegalArgumentException::class.java) { SplicedCopy.outputLength(input.size.toLong(), splices) }
        }
    }

    private fun copy(splices: List<Splice>): ByteArray {
        val output = ByteArrayOutputStream()
        SplicedCopy.write(BinaryReader(ByteArrayChannel(input)), output, splices)
        return output.toByteArray()
    }
}
