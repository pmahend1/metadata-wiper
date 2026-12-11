package com.prateekmahendrakar.metadatawiper.metadata

import com.prateekmahendrakar.metadatawiper.metadata.jpeg.JpegHandler
import com.prateekmahendrakar.metadatawiper.metadata.png.PngHandler
import org.junit.Assert.assertNull
import org.junit.Assert.assertSame
import org.junit.Assert.assertThrows
import org.junit.Test

class FormatHandlerRegistryTest {

    // region Methods

    @Test
    fun findsTheHandlerForEachFormat() {
        val jpeg = JpegHandler()
        val png = PngHandler()
        val registry = FormatHandlerRegistry(listOf(jpeg, png))
        assertSame(jpeg, registry.handlerFor(FileFormat.Jpeg))
        assertSame(png, registry.handlerFor(FileFormat.Png))
        assertNull(registry.handlerFor(FileFormat.Gif))
    }

    @Test
    fun rejectsTwoHandlersForOneFormat() {
        assertThrows(IllegalArgumentException::class.java) { FormatHandlerRegistry(listOf(JpegHandler(), JpegHandler())) }
    }

    // endregion Methods
}
