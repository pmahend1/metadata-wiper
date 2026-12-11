package com.prateekmahendrakar.metadatawiper.metadata.audiotag

import com.prateekmahendrakar.metadatawiper.metadata.MetadataCategory
import com.prateekmahendrakar.metadatawiper.metadata.MetadataItem
import com.prateekmahendrakar.metadatawiper.metadata.MetadataLabel
import org.junit.Assert.assertEquals
import org.junit.Test

class Id3FrameLabelsTest {

    // region Methods

    // APE keys are free text, so one that isn't a known tag is listed under its own name.
    @Test
    fun namesApeFieldsByTheirTagOrTheirOwnKey() {
        assertEquals(MetadataItem(MetadataCategory.People, MetadataLabel.ARTIST, "Alice", 20),
                     Id3FrameLabels.item(TagField("Artist", "Alice"), 20, isKept = false))
        assertEquals(MetadataItem(MetadataCategory.Other, "Mood", "Calm", 20),
                     Id3FrameLabels.item(TagField("Mood", "Calm"), 20, isKept = false))
        assertEquals(MetadataItem(MetadataCategory.Other, "Mood", "", 20),
                     Id3FrameLabels.item(TagField("Mood", null), 20, isKept = false))
    }

    // endregion Methods
}
