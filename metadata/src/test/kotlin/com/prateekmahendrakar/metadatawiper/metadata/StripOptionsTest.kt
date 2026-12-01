package com.prateekmahendrakar.metadatawiper.metadata

import org.junit.Assert.assertEquals
import org.junit.Test

class StripOptionsTest {

    // region Methods

    @Test
    fun keepsOnlyColorProfileOrientationMediaInfoAndAttachmentsByDefault() {
        val options = StripOptions()
        val kept = MetadataCategory.entries.filter { options.keeps(MetadataItem(it, "item")) }
        assertEquals(listOf(MetadataCategory.ColorProfile,
                            MetadataCategory.Orientation,
                            MetadataCategory.MediaInfo,
                            MetadataCategory.Attachment),
                     kept)
    }

    // Attachments are document content, so no option removes them.
    @Test
    fun keepsOnlyAttachmentsWhenEveryOptionIsOff() {
        val options = StripOptions(keepColorProfile = false, keepOrientation = false, keepMediaInfo = false)
        val kept = MetadataCategory.entries.filter { options.keeps(MetadataItem(it, "item")) }
        assertEquals(listOf(MetadataCategory.Attachment), kept)
    }

    // endregion Methods
}
