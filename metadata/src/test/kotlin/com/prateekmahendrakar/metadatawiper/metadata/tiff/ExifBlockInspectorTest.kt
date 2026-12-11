package com.prateekmahendrakar.metadatawiper.metadata.tiff

import com.prateekmahendrakar.metadatawiper.metadata.MetadataLabel
import com.prateekmahendrakar.metadatawiper.metadata.io.BinaryReader
import com.prateekmahendrakar.metadatawiper.metadata.io.ByteArrayChannel
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class ExifBlockInspectorTest {

    // region Methods

    @Test
    fun marksABlockTooShortForItsIdentifierAsDamaged() {
        val block = byteArrayOf(0x4D, 0x4D, 0, 42)
        val inspection = ExifBlockInspector.inspect(BinaryReader(ByteArrayChannel(block)), 0, block.size.toLong())

        assertTrue(inspection.isDamaged)
        assertEquals(listOf(MetadataLabel.EXIF_BLOCK), inspection.items.map { it.label })
    }

    // endregion Methods
}
