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
        assertEquals(MetadataItem(MetadataCategory.MediaInfo, MetadataLabel.COVER_ART, "", 20),
                     Id3FrameLabels.item(TagField("Cover Art (Front)", null), 20, isKept = true))
        assertEquals(MetadataItem(MetadataCategory.MediaInfo, MetadataLabel.TITLE, "Song", 20),
                     Id3FrameLabels.item(TagField("Title", "Song"), 20, isKept = true))
    }

    // Binary frames show their description, never their value.
    @Test
    fun namesBinaryFramesByTheirDescription() {
        assertEquals(listOf("", "owner", "id", "ch1", "toc"),
                     listOf(Id3Frame("APIC", 10, value = "ignored"),
                            Id3Frame("PRIV", 10, description = "owner"),
                            Id3Frame("UFID", 10, description = "id"),
                            Id3Frame("CHAP", 10, description = "ch1"),
                            Id3Frame("CTOC", 10, description = "toc")).map { Id3FrameLabels.item(it, isKept = false).detail })
    }

    @Test
    fun namesTextUserAndLinkFrames() {
        assertEquals(MetadataItem(MetadataCategory.Other, MetadataLabel.COMMENT, "", 10),
                     Id3FrameLabels.item(Id3Frame("COMM", 10), isKept = true))
        assertEquals(MetadataItem(MetadataCategory.Other, MetadataLabel.COMMENT, "note", 10),
                     Id3FrameLabels.item(Id3Frame("COMM", 10, description = "note"), isKept = false))
        assertEquals(MetadataItem(MetadataCategory.Other, MetadataLabel.TAG_FIELD, "", 10),
                     Id3FrameLabels.item(Id3Frame("TXXX", 10), isKept = false))
        assertEquals(MetadataItem(MetadataCategory.Other, "MOOD", "calm", 10),
                     Id3FrameLabels.item(Id3Frame("TXXX", 10, description = "MOOD", value = "calm"), isKept = false))
        assertEquals(MetadataItem(MetadataCategory.Other, MetadataLabel.WEB_LINK, "https://example.com", 10),
                     Id3FrameLabels.item(Id3Frame("WXXX", 10, value = "https://example.com"), isKept = false))
        assertEquals(MetadataItem(MetadataCategory.Other, MetadataLabel.TAG_FIELD, "XYZZ", 10),
                     Id3FrameLabels.item(Id3Frame("XYZZ", 10), isKept = false))
        assertEquals(MetadataItem(MetadataCategory.Other, MetadataLabel.TAG_FIELD, "XYZZ: v", 10),
                     Id3FrameLabels.item(Id3Frame("XYZZ", 10, value = "v"), isKept = false))
    }

    // endregion Methods
}
