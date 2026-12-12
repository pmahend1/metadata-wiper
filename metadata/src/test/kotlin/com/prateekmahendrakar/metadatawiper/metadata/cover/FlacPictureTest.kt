package com.prateekmahendrakar.metadatawiper.metadata.cover

import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test
import java.nio.ByteBuffer

class FlacPictureTest {

    // region Methods

    @Test
    fun readsThePictureFields() {
        val picture = FlacPicture.parse(picture())!!
        assertEquals(3, picture.type)
        assertEquals("Front", picture.description)
        assertArrayEquals(byteArrayOf(1, 2, 3, 4), picture.image)
    }

    // Every cut leaves a length that runs past the end, so none of them is a picture.
    @Test
    fun refusesEveryTruncation() {
        val bytes = picture()
        for (length in 0 until bytes.size) {
            assertNull("cut at $length", FlacPicture.parse(bytes.copyOf(length)))
        }
    }

    private fun picture(): ByteArray {
        val mimeType = "image/jpeg".toByteArray()
        val description = "Front".toByteArray()
        return ByteBuffer.allocate(4 + 4 + mimeType.size + 4 + description.size + 16 + 4 + 4)
                         .putInt(3).putInt(mimeType.size).put(mimeType).putInt(description.size).put(description)
                         .put(ByteArray(16)).putInt(4).put(byteArrayOf(1, 2, 3, 4))
                         .array()
    }

    // endregion Methods
}
