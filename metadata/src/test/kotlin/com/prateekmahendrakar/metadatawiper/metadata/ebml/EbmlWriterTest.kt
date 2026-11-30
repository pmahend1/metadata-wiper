package com.prateekmahendrakar.metadatawiper.metadata.ebml

import com.prateekmahendrakar.metadatawiper.metadata.io.BinaryReader
import com.prateekmahendrakar.metadatawiper.metadata.io.ByteArrayChannel
import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.ByteArrayOutputStream

class EbmlWriterTest {

    // region Methods

    @Test
    fun writesShortestSizes() {
        assertArrayEquals(byteArrayOf(0x44, 0x87.toByte(), 0x82.toByte(), 'h'.code.toByte(), 'i'.code.toByte()), EbmlWriter.text(EbmlId.TAG_STRING, "hi"))
        assertArrayEquals(EbmlBuilder.unsigned(EbmlId.TARGET_TYPE_VALUE, 50), EbmlWriter.unsigned(EbmlId.TARGET_TYPE_VALUE, 50))
        for (length in listOf(0, 1, 126, 127, 128, 16_382, 16_383, 16_384)) {
            assertArrayEquals("$length bytes", EbmlBuilder.element(EbmlId.FILE_DATA, ByteArray(length)), EbmlWriter.element(EbmlId.FILE_DATA, ByteArray(length)))
        }
    }

    // Every gap gets filled, including the 1-byte one no Void can fill, and across both Void header sizes.
    @Test
    fun rewritesInPlaceForEveryGap() {
        val content = EbmlWriter.text(EbmlId.TAG_STRING, "kept")
        for (spare in 0..300) {
            val original = EbmlBuilder.element(EbmlId.TAGS, ByteArray(content.size + spare) { 0x55 })
            val element = read(original)

            val range = EbmlWriter.rewrite(element, content)!!
            val output = ByteArrayOutputStream().also { range.writeTo(it) }.toByteArray()

            assertEquals("spare $spare", original.size, output.size)
            val rewritten = read(output)
            assertEquals("spare $spare", EbmlId.TAGS, rewritten.id)
            assertEquals("spare $spare", original.size.toLong(), rewritten.end)
            val children = EbmlReader(BinaryReader(ByteArrayChannel(output))).children(rewritten)
            assertArrayEquals("spare $spare", content, output.copyOfRange(children[0].start.toInt(), children[0].end.toInt()))
            assertTrue("spare $spare", children.drop(1).all { it.id == EbmlId.VOID })
            assertTrue("spare $spare", output.copyOfRange(children[0].end.toInt(), output.size).none { it == 0x55.toByte() })
        }
    }

    @Test
    fun refusesContentThatDoesNotFit() {
        val element = read(EbmlBuilder.element(EbmlId.TAGS, ByteArray(4)))
        assertNull(EbmlWriter.rewrite(element, ByteArray(5)))
    }

    private fun read(bytes: ByteArray): EbmlElement = EbmlReader(BinaryReader(ByteArrayChannel(bytes))).readElement(0, bytes.size.toLong(), 0)

    // endregion Methods
}
