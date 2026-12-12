package com.prateekmahendrakar.metadatawiper.metadata.pdf

import com.prateekmahendrakar.metadatawiper.metadata.MalformedFileException
import com.prateekmahendrakar.metadatawiper.metadata.io.ByteArrayChannel
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertThrows
import org.junit.Assert.assertTrue
import org.junit.Test

// Files laid out by hand, so each cross-reference entry can point wherever a test needs.
class PdfObjectResolverTest {

    // region Methods

    @Test
    fun followsReferenceChainsUpToTheLimit() {
        val chain = (1..40).map { it to if (it == 40) "7" else "${it + 1} 0 R" }
        val [bytes, offsets] = file(*chain.toTypedArray())
        val resolver = resolver(bytes, inUse(offsets))

        assertEquals(PdfNumber("7"), resolver.resolve(PdfReference(37, 0)))
        assertThrows(MalformedFileException::class.java) { resolver.resolve(PdfReference(1, 0)) }
    }

    @Test
    fun readsLengthsOnlyFromIntegerObjectsWithTheirOwnNumber() {
        val [bytes, offsets] = file(4 to "9", 5 to "/Name", 10 to objectStream(11 to "12"))
        val entries = inUse(offsets) + mapOf(7 to PdfInUseEntry(offsets.getValue(4), 0),
                                             6 to PdfInUseEntry(2, 0),
                                             11 to PdfCompressedEntry(10, 0))
        val resolver = resolver(bytes, entries)

        assertEquals(9L, resolver.lengthOf(PdfReference(4, 0)))
        assertEquals(12L, resolver.lengthOf(PdfReference(11, 0)))
        for (number in listOf(5, 6, 7, 8)) {
            assertNull("Object $number", resolver.lengthOf(PdfReference(number, 0)))
        }
    }

    @Test
    fun readsObjectsFromMoreObjectStreamsThanItKeeps() {
        val streams = (30..34).map { it to objectStream(it + 10 to "${it + 100}") }
        val [bytes, offsets] = file(*streams.toTypedArray())
        val resolver = resolver(bytes, inUse(offsets) + (40..44).associateWith { PdfCompressedEntry(it - 10, 0) })

        assertEquals((130..134).map { PdfNumber("$it") }, (40..44).map { resolver.resolve(PdfReference(it, 0)) })
        assertEquals(PdfNumber("130"), resolver.resolve(PdfReference(40, 0)))
    }

    @Test
    fun rejectsObjectStreamsThatDontHoldTheObjectOrNeedItToBeRead() {
        val [bytes, offsets] = file(10 to objectStream(11 to "12"), 20 to objectStream(21 to "22", count = "21 0 R"))
        val resolver = resolver(bytes, inUse(offsets) + mapOf(12 to PdfCompressedEntry(10, 0), 21 to PdfCompressedEntry(20, 0)))

        for (number in listOf(12, 21)) {
            assertThrows("Object $number", MalformedFileException::class.java) { resolver.resolve(PdfReference(number, 0)) }
        }
    }

    // An offset outside the file, even counted from the header, sends the reader to a scan, which it does once.
    @Test
    fun scansForObjectsTheCrossReferenceMisplaces() {
        val [bytes, _: Map<Int, Long>] = file(1 to "101", 2 to "102")
        val resolver = PdfObjectResolver(PdfInput(ByteArrayChannel(bytes)), mapOf(1 to PdfInUseEntry(-5, 0), 2 to PdfInUseEntry(99_999, 0)), 3)

        assertEquals(PdfNumber("101"), resolver.resolve(PdfReference(1, 0)))
        assertEquals(PdfNumber("102"), resolver.resolve(PdfReference(2, 0)))
        assertTrue(resolver.repaired)
    }

    // Each object after the header, and where it starts.
    private fun file(vararg objects: Pair<Int, String>): Pair<ByteArray, Map<Int, Long>> {
        val output = StringBuilder("%PDF-1.7\n")
        val offsets = mutableMapOf<Int, Long>()
        for ([number, body] in objects) {
            offsets[number] = output.length.toLong()
            output.append("$number 0 obj\n$body\nendobj\n")
        }
        return output.toString().toByteArray(Charsets.ISO_8859_1) to offsets
    }

    private fun objectStream(vararg objects: Pair<Int, String>,
                             count: String = objects.size.toString()): String {
        val header = StringBuilder()
        var offset = 0
        for ([number, body] in objects) {
            header.append("$number $offset ")
            offset += body.length + 1
        }
        val data = header.toString() + objects.joinToString(" ") { it.second }
        return "<< /Type /ObjStm /N $count /First ${header.length} /Length ${data.length} >>\nstream\n$data\nendstream"
    }

    private fun inUse(offsets: Map<Int, Long>): Map<Int, PdfXrefEntry> = offsets.mapValues { PdfInUseEntry(it.value, 0) }

    private fun resolver(bytes: ByteArray,
                         entries: Map<Int, PdfXrefEntry>): PdfObjectResolver = PdfObjectResolver(PdfInput(ByteArrayChannel(bytes)), entries, 0)

    // endregion Methods
}
