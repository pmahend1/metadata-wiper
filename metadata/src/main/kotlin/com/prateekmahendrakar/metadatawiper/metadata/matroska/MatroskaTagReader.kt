package com.prateekmahendrakar.metadatawiper.metadata.matroska

import com.prateekmahendrakar.metadatawiper.metadata.Iso6709
import com.prateekmahendrakar.metadatawiper.metadata.MalformedFileException
import com.prateekmahendrakar.metadatawiper.metadata.MetadataCategory
import com.prateekmahendrakar.metadatawiper.metadata.MetadataItem
import com.prateekmahendrakar.metadatawiper.metadata.MetadataLabel
import com.prateekmahendrakar.metadatawiper.metadata.ebml.EbmlElement
import com.prateekmahendrakar.metadatawiper.metadata.ebml.EbmlId
import com.prateekmahendrakar.metadatawiper.metadata.ebml.EbmlReader
import com.prateekmahendrakar.metadatawiper.metadata.ebml.EbmlWriter

/*
 * Lists what a Tags element holds, one item per SimpleTag. A tag that can't be parsed reports
 * the whole element instead of failing the file, and the element is then voided whole. The one
 * exception is song and movie info in a Tag about the whole file, which MediaInfoTags can keep:
 * those SimpleTags are reported as MediaInfo.
 */
class MatroskaTagReader(private val ebml: EbmlReader) {

    // region State

    private val dates = MetadataCategory.DateTime
    private val people = MetadataCategory.People
    private val software = MetadataCategory.Software
    private val other = MetadataCategory.Other

    // What a song or movie is. The Matroska names first, then those ffmpeg and music taggers write.
    private val mediaInfoTags = mapOf("TITLE" to (other to MetadataLabel.TITLE),
                                      "SUBTITLE" to (other to MetadataLabel.SUBTITLE),
                                      "ARTIST" to (people to MetadataLabel.ARTIST),
                                      "LEAD_PERFORMER" to (people to MetadataLabel.PERFORMER),
                                      "ACCOMPANIMENT" to (people to MetadataLabel.ALBUM_ARTIST),
                                      "COMPOSER" to (people to MetadataLabel.COMPOSER),
                                      "LYRICIST" to (people to MetadataLabel.LYRICIST),
                                      "GENRE" to (other to MetadataLabel.GENRE),
                                      "PART_NUMBER" to (other to MetadataLabel.TRACK_NUMBER),
                                      "ALBUM" to (other to MetadataLabel.ALBUM),
                                      "ALBUM_ARTIST" to (people to MetadataLabel.ALBUM_ARTIST),
                                      "ALBUMARTIST" to (people to MetadataLabel.ALBUM_ARTIST),
                                      "GROUPING" to (other to MetadataLabel.GROUPING),
                                      "TRACKNUMBER" to (other to MetadataLabel.TRACK_NUMBER),
                                      "DISC" to (other to MetadataLabel.DISC_NUMBER),
                                      "DISCNUMBER" to (other to MetadataLabel.DISC_NUMBER))

    private val knownTags = mapOf("DATE_RECORDED" to (dates to MetadataLabel.DATE_TIME_ORIGINAL),
                                  "DATE_DIGITIZED" to (dates to MetadataLabel.DATE_TIME_DIGITIZED),
                                  "DATE_ENCODED" to (dates to MetadataLabel.TIMESTAMP),
                                  "DATE_TAGGED" to (dates to MetadataLabel.TIMESTAMP),
                                  "DATE_WRITTEN" to (dates to MetadataLabel.TIMESTAMP),
                                  "DATE_RELEASED" to (dates to MetadataLabel.TIMESTAMP),
                                  "_STATISTICS_WRITING_DATE_UTC" to (dates to MetadataLabel.TIMESTAMP),
                                  "COPYRIGHT" to (people to MetadataLabel.COPYRIGHT),
                                  "ENCODER" to (software to MetadataLabel.SOFTWARE),
                                  "_STATISTICS_WRITING_APP" to (software to MetadataLabel.SOFTWARE),
                                  "COMMENT" to (other to MetadataLabel.COMMENT),
                                  "DESCRIPTION" to (other to MetadataLabel.IMAGE_DESCRIPTION_PROPERTY),
                                  "SUMMARY" to (other to MetadataLabel.IMAGE_DESCRIPTION_PROPERTY),
                                  "SYNOPSIS" to (other to MetadataLabel.IMAGE_DESCRIPTION_PROPERTY)) + mediaInfoTags

    // Targets naming a track, edition, chapter or attachment. A Tag without them is about the whole file.
    private val targetUidIds = setOf(EbmlId.TAG_TRACK_UID, EbmlId.TAG_EDITION_UID, EbmlId.TAG_CHAPTER_UID, EbmlId.TAG_ATTACHMENT_UID)

    // Names of people and organisations. These keep the file's own tag name as their label.
    private val peopleTags = setOf("ARRANGER", "CONDUCTOR", "DIRECTOR", "ASSISTANT_DIRECTOR", "DIRECTOR_OF_PHOTOGRAPHY", "ACTOR",
                                   "WRITTEN_BY", "SCREENPLAY_BY", "EDITED_BY", "PRODUCER", "COPRODUCER", "EXECUTIVE_PRODUCER",
                                   "ENCODED_BY", "MIXED_BY", "REMIXED_BY", "PRODUCTION_STUDIO", "PUBLISHER", "THANKS_TO")

    // Stream statistics muxers write for every track. They say nothing about who made the file, so listing them is noise.
    private val statisticsTags = setOf("DURATION", "BPS", "NUMBER_OF_FRAMES", "NUMBER_OF_BYTES", "_STATISTICS_TAGS")

    private companion object {
        const val LOCATION = "LOCATION"

        // A name or title is a line; a longer value is more likely hiding something, and it's past what readText reads.
        const val MAX_KEPT_TEXT_SIZE = 4096L
    }

    // endregion State

    // region Methods

    // [keepsMediaInfo] when the element's song info can be kept, which only MediaInfoTags decides.
    fun read(tags: EbmlElement,
             keepsMediaInfo: Boolean = false): List<MetadataItem> {
        val found = try {
            ebml.children(tags).filter { it.id == EbmlId.TAG }
                               .flatMap { tag ->
                                   val keepsTag = keepsMediaInfo && isAboutWholeFile(tag)
                                   ebml.children(tag).filter { it.id == EbmlId.SIMPLE_TAG }
                                                     .flatMap { simpleTag(it, isKept = keepsTag && isMediaInfo(it)) }
                               }
        } catch (_: MalformedFileException) {
            emptyList()
        }
        if (found.isEmpty()) {
            return listOf(MetadataItem(other, MetadataLabel.TAGS, byteSize = tags.span.length))
        }
        return found
    }

    /*
     * The Tag as it's kept: its target level and only its song and movie info, each SimpleTag
     * rebuilt from its name, language and text up to the first zero. Null when nothing in it is
     * kept, which includes every Tag about one track, edition, chapter or attachment.
     */
    fun keptTag(tag: EbmlElement): ByteArray? {
        if (isAboutWholeFile(tag) == false) {
            return null
        }
        val children = ebml.children(tag)
        val kept = children.filter { it.id == EbmlId.SIMPLE_TAG && isMediaInfo(it) }
        if (kept.isEmpty()) {
            return null
        }
        val targets = children.firstOrNull { it.id == EbmlId.TARGETS }?.let { keptTargets(it) } ?: ByteArray(0)
        val simpleTags = kept.map { simpleTag ->
            val fields = ebml.children(simpleTag).mapNotNull { field ->
                when (field.id) {
                    EbmlId.TAG_NAME, EbmlId.TAG_LANGUAGE, EbmlId.TAG_LANGUAGE_BCP47, EbmlId.TAG_STRING -> EbmlWriter.text(field.id, text(field))
                    else -> null
                }
            }
            EbmlWriter.element(EbmlId.SIMPLE_TAG, concat(fields))
        }
        return EbmlWriter.element(EbmlId.TAG, EbmlWriter.element(EbmlId.TARGETS, targets) + concat(simpleTags))
    }

    private fun keptTargets(targets: EbmlElement): ByteArray {
        val fields = ebml.children(targets).mapNotNull { field ->
            when {
                field.id == EbmlId.TARGET_TYPE_VALUE && field.dataLength <= Long.SIZE_BYTES -> EbmlWriter.unsigned(field.id, ebml.readUnsigned(field))
                field.id == EbmlId.TARGET_TYPE && field.dataLength <= MAX_KEPT_TEXT_SIZE -> EbmlWriter.text(field.id, text(field))
                else -> null
            }
        }
        return concat(fields)
    }

    private fun isAboutWholeFile(tag: EbmlElement): Boolean {
        val targets = ebml.children(tag).firstOrNull { it.id == EbmlId.TARGETS } ?: return true
        return ebml.children(targets).none { it.id in targetUidIds }
    }

    private fun isMediaInfo(simpleTag: EbmlElement): Boolean {
        val children = ebml.children(simpleTag)
        val name = children.firstOrNull { it.id == EbmlId.TAG_NAME } ?: return false
        val value = children.firstOrNull { it.id == EbmlId.TAG_STRING } ?: return false
        return name.dataLength <= MAX_KEPT_TEXT_SIZE && value.dataLength <= MAX_KEPT_TEXT_SIZE && text(name).uppercase() in mediaInfoTags
    }

    // EBML strings end at the first zero; anything after it is left over from an earlier value.
    private fun text(element: EbmlElement): String = ebml.readText(element).substringBefore('\u0000')

    // A SimpleTag can nest others, which refine it (an ARTIST's URL, say). Only the outer one is ever kept.
    private fun simpleTag(simpleTag: EbmlElement,
                          isKept: Boolean = false): List<MetadataItem> {
        val children = ebml.children(simpleTag)
        val name = children.firstOrNull { it.id == EbmlId.TAG_NAME }?.let { text(it) } ?: ""
        val value = children.firstOrNull { it.id == EbmlId.TAG_STRING }?.let { text(it) } ?: ""
        val nested = children.filter { it.id == EbmlId.SIMPLE_TAG }.flatMap { simpleTag(it) }
        if (name.uppercase() in statisticsTags) {
            return nested
        }
        return listOf(item(name, value, simpleTag.span.length, isKept)) + nested
    }

    private fun item(name: String,
                     value: String,
                     size: Long,
                     isKept: Boolean): MetadataItem {
        val key = name.uppercase()
        val known = knownTags[key]
        return when {
            key == LOCATION -> MetadataItem(MetadataCategory.Location, MetadataLabel.GPS, Iso6709.coordinates(value).ifEmpty { value }, size)
            isKept && known != null -> MetadataItem(MetadataCategory.MediaInfo, known.second, value, size)
            known != null -> MetadataItem(known.first, known.second, value, size)
            key in peopleTags -> MetadataItem(people, name, value, size)
            name.isEmpty() -> MetadataItem(other, MetadataLabel.TAGS, value, size)
            else -> MetadataItem(other, name, value, size)
        }
    }

    private fun concat(parts: List<ByteArray>): ByteArray = parts.fold(ByteArray(0)) { all, part -> all + part }

    // endregion Methods
}
