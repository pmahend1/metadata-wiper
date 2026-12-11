package com.prateekmahendrakar.metadatawiper.metadata.cover

import com.prateekmahendrakar.metadatawiper.metadata.StripOptions
import org.junit.Assert.assertNull
import org.junit.Test

class CoverArtTest {

    // region Methods

    // Pictures over the size limit, and pictures that aren't whole, are removed rather than kept.
    @Test
    fun keepsNoCoverItCantClean() {
        val jpeg = javaClass.getResourceAsStream("/fixtures/jpeg-camera.jpg")!!.use { it.readBytes() }
        val truncated = jpeg.copyOf(jpeg.size / 2)
        assertNull(CoverArt.inspect(truncated))
        assertNull(CoverArt.clean(truncated, StripOptions()))
        assertNull(CoverArt.inspect(jpeg + ByteArray(CoverArt.MAX_SIZE)))
    }

    // endregion Methods
}
