package com.prateekmahendrakar.metadatawiper.metadata.audiotag

import com.prateekmahendrakar.metadatawiper.metadata.Iso6709
import com.prateekmahendrakar.metadatawiper.metadata.MetadataCategory
import com.prateekmahendrakar.metadatawiper.metadata.MetadataItem
import com.prateekmahendrakar.metadatawiper.metadata.MetadataLabel
import com.prateekmahendrakar.metadatawiper.metadata.MetadataWarning
import com.prateekmahendrakar.metadatawiper.metadata.MetadataWarningKind
import com.prateekmahendrakar.metadatawiper.metadata.StripOptions
import com.prateekmahendrakar.metadatawiper.metadata.cover.FlacPicture
import java.util.Base64

/*
 * Plans a Vorbis comment, as FLAC, Ogg Vorbis and Opus carry it. Every field is reported by
 * name. With StripOptions.keepMediaInfo the comment is rewritten with only its song info and
 * an empty vendor string, and METADATA_BLOCK_PICTURE covers are kept cleaned; otherwise, or
 * when nothing is kept, it's cut. Items don't depend on the options, so inspecting a file and
 * stripping it report the same findings.
 */
object VorbisCommentPlanner {

    // region State

    private val people = MetadataCategory.People
    private val dates = MetadataCategory.DateTime
    private val other = MetadataCategory.Other

    // The names the Xiph recommendations and common taggers use for what a song is.
    private val mediaInfoFields = mapOf("TITLE" to (other to MetadataLabel.TITLE),
                                        "SUBTITLE" to (other to MetadataLabel.SUBTITLE),
                                        "GROUPING" to (other to MetadataLabel.GROUPING),
                                        "ARTIST" to (people to MetadataLabel.ARTIST),
                                        "ALBUMARTIST" to (people to MetadataLabel.ALBUM_ARTIST),
                                        "ALBUM ARTIST" to (people to MetadataLabel.ALBUM_ARTIST),
                                        "ALBUM_ARTIST" to (people to MetadataLabel.ALBUM_ARTIST),
                                        "PERFORMER" to (people to MetadataLabel.PERFORMER),
                                        "COMPOSER" to (people to MetadataLabel.COMPOSER),
                                        "LYRICIST" to (people to MetadataLabel.LYRICIST),
                                        "ALBUM" to (other to MetadataLabel.ALBUM),
                                        "TRACKNUMBER" to (other to MetadataLabel.TRACK_NUMBER),
                                        "TRACKTOTAL" to (other to MetadataLabel.TRACK_NUMBER),
                                        "TOTALTRACKS" to (other to MetadataLabel.TRACK_NUMBER),
                                        "DISCNUMBER" to (other to MetadataLabel.DISC_NUMBER),
                                        "DISCTOTAL" to (other to MetadataLabel.DISC_NUMBER),
                                        "TOTALDISCS" to (other to MetadataLabel.DISC_NUMBER),
                                        "GENRE" to (other to MetadataLabel.GENRE))

    private val knownFields = mapOf("DATE" to (dates to MetadataLabel.RECORDING_DATE),
                                    "YEAR" to (dates to MetadataLabel.RECORDING_DATE),
                                    "ORIGINALDATE" to (dates to MetadataLabel.RELEASE_DATE),
                                    "ORIGINALYEAR" to (dates to MetadataLabel.RELEASE_DATE),
                                    "ORIGINALARTIST" to (people to MetadataLabel.ORIGINAL_ARTIST),
                                    "COPYRIGHT" to (people to MetadataLabel.COPYRIGHT),
                                    "ENCODER" to (MetadataCategory.Software to MetadataLabel.SOFTWARE),
                                    "ENCODED-BY" to (people to MetadataLabel.ENCODED_BY),
                                    "ENCODEDBY" to (people to MetadataLabel.ENCODED_BY),
                                    "ENCODED_BY" to (people to MetadataLabel.ENCODED_BY),
                                    "COMMENT" to (other to MetadataLabel.COMMENT),
                                    "DESCRIPTION" to (other to MetadataLabel.IMAGE_DESCRIPTION_PROPERTY),
                                    "LYRICS" to (other to MetadataLabel.LYRICS),
                                    "UNSYNCEDLYRICS" to (other to MetadataLabel.LYRICS),
                                    LEGACY_COVER_ART to (MetadataCategory.Thumbnail to MetadataLabel.COVER_ART)) + mediaInfoFields

    // Names of people and organizations. These keep the file's own field name as their label.
    private val peopleFields = setOf("CONTACT", "ORGANIZATION", "LABEL", "PUBLISHER", "CONDUCTOR", "ARRANGER", "REMIXER",
                                     "PRODUCER", "ENGINEER", "MIXER", "DJMIXER", "WRITER")

    private const val LOCATION = "LOCATION"
    private const val PICTURE = "METADATA_BLOCK_PICTURE"

    // A base64 image with no picture header, which some old taggers wrote. It isn't kept, as it can't be described.
    private const val LEGACY_COVER_ART = "COVERART"

    // A name or title is a line; a longer value is more likely hiding something. It's also the most of a value the report shows.
    private const val MAX_KEPT_TEXT_SIZE = 4096

    // endregion State

    // region Methods

    // [keepsTags] is false when the comment can't keep anything, such as a second comment in one file.
    fun plan(body: ByteArray,
             options: StripOptions,
             keepsTags: Boolean = true): VorbisCommentPlan {
        val comment = VorbisCommentReader.read(body)
        val canKeep = keepsTags && comment.isDamaged == false
        val items = mutableListOf<MetadataItem>()
        val kept = mutableListOf<ByteArray>()

        if (comment.vendor.isNotEmpty()) {
            items += MetadataItem(MetadataCategory.Software, MetadataLabel.SOFTWARE, display(comment.vendor), comment.vendor.length.toLong())
        }
        for (field in comment.fields) {
            val picture = if (canKeep && field.name == PICTURE) decodePicture(field.value) else null
            val coverItems = picture?.coverItems()
            val isKept = canKeep && (coverItems != null || isKeptText(field))
            items += item(field, picture, isKept)
            coverItems?.let { items += it }

            if (isKept && options.keepMediaInfo) {
                val entry = if (picture == null) field.entry else cleanedPictureEntry(field, picture, options)
                entry?.let { kept += it }
            }
        }

        val warnings = mutableListOf<MetadataWarning>()
        if (comment.isDamaged) {
            items += MetadataItem(other, MetadataLabel.TAGS, "Vorbis", body.size.toLong())
            warnings += MetadataWarning(MetadataWarningKind.DamagedTag)
        }
        val rewritten = if (kept.isEmpty()) null else VorbisCommentReader.write(ByteArray(0), kept)
        return VorbisCommentPlan(items, warnings, rewritten)
    }

    private fun isKeptText(field: VorbisCommentField): Boolean {
        return field.name in mediaInfoFields && field.entry.size - field.name.length - 1 <= MAX_KEPT_TEXT_SIZE && field.value.isNotBlank()
    }

    private fun item(field: VorbisCommentField,
                     picture: FlacPicture?,
                     isKept: Boolean): MetadataItem {
        val size = field.entry.size.toLong()
        if (field.name == PICTURE) {
            val category = if (isKept) MetadataCategory.MediaInfo else MetadataCategory.Thumbnail
            return MetadataItem(category, MetadataLabel.COVER_ART, picture?.description.orEmpty(), size)
        }
        if (field.name == LOCATION) {
            return MetadataItem(MetadataCategory.Location, MetadataLabel.GPS, Iso6709.coordinates(field.value).ifEmpty { display(field.value) }, size)
        }
        val known = knownFields[field.name]
        val value = if (field.name == LEGACY_COVER_ART) "" else display(field.value)
        return when {
            known != null -> MetadataItem(if (isKept) MetadataCategory.MediaInfo else known.first, known.second, value, size)
            field.name in peopleFields -> MetadataItem(people, field.name, value, size)
            field.name.isEmpty() -> MetadataItem(other, MetadataLabel.TAG_FIELD, value, size)
            else -> MetadataItem(other, field.name, value, size)
        }
    }

    private fun decodePicture(value: String): FlacPicture? {
        val bytes = try {
            Base64.getMimeDecoder().decode(value)
        } catch (_: IllegalArgumentException) {
            return null
        }
        return FlacPicture.parse(bytes)
    }

    private fun cleanedPictureEntry(field: VorbisCommentField,
                                    picture: FlacPicture,
                                    options: StripOptions): ByteArray? {
        val cleaned = picture.cleaned(options) ?: return null
        val name = field.entry.copyOf(field.name.length + 1)
        return name + Base64.getEncoder().encode(cleaned)
    }

    private fun display(value: String): String = value.take(MAX_KEPT_TEXT_SIZE).trim()

    // endregion Methods
}
