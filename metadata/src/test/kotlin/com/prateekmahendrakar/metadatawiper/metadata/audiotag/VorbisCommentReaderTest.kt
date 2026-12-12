package com.prateekmahendrakar.metadatawiper.metadata.audiotag

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class VorbisCommentReaderTest {

    // region Methods

    @Test
    fun keepsTheFieldsBeforeACountThatPromisesMore() {
        val body = VorbisCommentReader.write("vendor".toByteArray(), listOf("TITLE=Song".toByteArray()))
        body[4 + 6] = 2

        val comment = VorbisCommentReader.read(body)
        assertTrue(comment.isDamaged)
        assertEquals("vendor", comment.vendor)
        assertEquals(listOf("TITLE"), comment.fields.map { it.name })
    }

    @Test
    fun stopsAtAFieldWithoutAnEqualsSign() {
        val body = VorbisCommentReader.write("vendor".toByteArray(), listOf("TITLE=Song".toByteArray(), "Unnamed".toByteArray()))

        val comment = VorbisCommentReader.read(body)
        assertTrue(comment.isDamaged)
        assertEquals(listOf("TITLE"), comment.fields.map { it.name })
    }

    // endregion Methods
}
