package com.prateekmahendrakar.metadatawiper.metadata.audiotag

import com.prateekmahendrakar.metadatawiper.metadata.MetadataCategory
import com.prateekmahendrakar.metadatawiper.metadata.MetadataItem
import com.prateekmahendrakar.metadatawiper.metadata.MetadataLabel
import com.prateekmahendrakar.metadatawiper.metadata.MetadataWarning
import com.prateekmahendrakar.metadatawiper.metadata.MetadataWarningKind
import com.prateekmahendrakar.metadatawiper.metadata.StripOptions
import com.prateekmahendrakar.metadatawiper.metadata.audiotag.TrailingTagBuilder.apeText
import com.prateekmahendrakar.metadatawiper.metadata.io.ByteArrayChannel
import com.prateekmahendrakar.metadatawiper.metadata.io.FileSpan
import com.prateekmahendrakar.metadatawiper.metadata.jpeg.JpegTestData
import com.prateekmahendrakar.metadatawiper.metadata.mpegaudio.AudioFrames
import org.junit.Assert.assertEquals
import org.junit.Test

class AudioTagPlannerTest {

    // region State

    private val audio = AudioFrames.mp3Stream(3)

    // endregion State

    // region Methods

    // A trailing tag is cut whole, so a damaged one is listed as one row after the fields that could be read.
    @Test
    fun listsTrailingTagsAndWarnsAboutDamagedOnes() {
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

    // ID3v1 keeps its title, artist, album, track and genre; a tag with none of them is cut whole.
    @Test
    fun keepsAnId3v1TagOnlyWhenAKeptFieldHasAValue() {
        val cases = mapOf("only a year and comment" to (TrailingTagBuilder.id3v1(year = "2026", comment = "note") to 0),
                          "a blank title" to (TrailingTagBuilder.id3v1(title = "   ") to 0),
                          "a track" to (TrailingTagBuilder.id3v1(track = 7) to 128),
                          "a genre" to (TrailingTagBuilder.id3v1(genre = 17) to 128),
                          "a title" to (TrailingTagBuilder.id3v1(title = "Song") to 128))
        for ([name, case] in cases) {
            val [tag, keptSize] = case
            val channel = ByteArrayChannel(audio + tag)
            val plan = AudioTagPlanner(channel).plan(emptyList(), TrailingTagReader(channel).read(), StripOptions())
            assertEquals(name, keptSize, plan.splices.single().replacement.size)
        }
    }

    // Only a cover whose picture can be read is kept; the others go with the rest of the tag.
    @Test
    fun keepsOnlyTheCoversItCanRead() {
        val photo = JpegTestData.fixture("jpeg-camera.jpg")
        val readable = Id3Builder.frame("APIC", byteArrayOf(0) + Id3Builder.latin1("image/jpeg") + byteArrayOf(3) + Id3Builder.latin1("Front") + photo)
        val unreadable = Id3Builder.frame("APIC", byteArrayOf(0) + Id3Builder.latin1("image/jpeg") + byteArrayOf(4) + Id3Builder.latin1("Back") + Id3Builder.ascii("not a picture"))
        val cut = Id3Builder.frame("APIC", byteArrayOf(0) + Id3Builder.ascii("image/jpeg"))
        val tag = Id3Builder.tag(listOf(Id3Builder.textFrame("TIT2", "Song"), readable, unreadable, cut))
        val plan = AudioTagPlanner(ByteArrayChannel(tag + audio)).plan(listOf(FileSpan(0, tag.size.toLong())), emptyList(), StripOptions())

        assertEquals(listOf(MetadataCategory.MediaInfo, MetadataCategory.MediaInfo, MetadataCategory.Thumbnail, MetadataCategory.Thumbnail),
                     plan.items.take(4).map { it.category })
        val kept = Id3v2Reader(ByteArrayChannel(plan.splices.single().replacement)).read(0)
        assertEquals(listOf("TIT2", "APIC"), kept.frames.map { it.id })
    }

    // endregion Methods
}
