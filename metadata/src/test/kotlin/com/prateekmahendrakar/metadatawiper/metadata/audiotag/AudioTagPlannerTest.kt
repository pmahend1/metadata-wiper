package com.prateekmahendrakar.metadatawiper.metadata.audiotag

import com.prateekmahendrakar.metadatawiper.metadata.MetadataCategory
import com.prateekmahendrakar.metadatawiper.metadata.MetadataItem
import com.prateekmahendrakar.metadatawiper.metadata.MetadataLabel
import com.prateekmahendrakar.metadatawiper.metadata.MetadataWarning
import com.prateekmahendrakar.metadatawiper.metadata.MetadataWarningKind
import com.prateekmahendrakar.metadatawiper.metadata.StripOptions
import com.prateekmahendrakar.metadatawiper.metadata.audiotag.TrailingTagBuilder.apeText
import com.prateekmahendrakar.metadatawiper.metadata.io.ByteArrayChannel
import com.prateekmahendrakar.metadatawiper.metadata.mpegaudio.AudioFrames
import org.junit.Assert.assertEquals
import org.junit.Test

class AudioTagPlannerTest {

    // region Methods

    // A trailing tag is cut whole, so a damaged one is listed as one row after the fields that could be read.
    @Test
    fun listsTrailingTagsAndWarnsAboutDamagedOnes() {
        val audio = AudioFrames.mp3Stream(3)
        val ape = TrailingTagBuilder.ape(listOf(apeText("Artist", "Alice"), apeText("Title", "Song")))
        val brokenApe = ape.copyOf().also { it[32 + 8 + 7 + 5 + 8] = 0x01 }
        val id3 = Id3Builder.tag(listOf(Id3Builder.textFrame("TPE1", "Bob")), flags = Id3Builder.FLAG_FOOTER)
        val bytes = audio + brokenApe + id3
        val channel = ByteArrayChannel(bytes)

        val plan = AudioTagPlanner(channel).plan(emptyList(), TrailingTagReader(channel).read(), StripOptions())
        assertEquals(listOf(MetadataItem(MetadataCategory.People, MetadataLabel.ARTIST, "Bob", 4),
                            MetadataItem(MetadataCategory.People, MetadataLabel.ARTIST, "Alice", 0),
                            MetadataItem(MetadataCategory.Other, MetadataLabel.TAGS, "Ape", brokenApe.size.toLong())),
                     plan.items)
        assertEquals(listOf(MetadataWarning(MetadataWarningKind.DamagedTag)), plan.warnings)
    }

    // endregion Methods
}
