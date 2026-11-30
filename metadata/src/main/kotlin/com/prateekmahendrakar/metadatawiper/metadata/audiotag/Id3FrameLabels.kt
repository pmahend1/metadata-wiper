package com.prateekmahendrakar.metadatawiper.metadata.audiotag

import com.prateekmahendrakar.metadatawiper.metadata.MetadataCategory
import com.prateekmahendrakar.metadatawiper.metadata.MetadataItem
import com.prateekmahendrakar.metadatawiper.metadata.MetadataLabel

/*
 * How ID3 frames, and the trailing-tag fields named after them, appear in the report. The
 * frames in [mediaInfoFrames] say what a song is rather than who had it, and they're reported
 * as MediaInfo when the handler can keep them, so the "keep song info" option covers them.
 * Where they can't be kept, they get the category they'd have without it.
 */
object Id3FrameLabels {

    // region State

    val mediaInfoFrames = setOf("TIT1", "TIT2", "TIT3", "TALB", "TPE1", "TPE2", "TPE3", "TPE4", "TCOM", "TEXT",
                                "TRCK", "TPOS", "TCON", "APIC")

    // Text frames are a line or two; a huge one is more likely hiding something than naming a song.
    const val MAX_KEPT_TEXT_FRAME_SIZE = 64L * 1024

    private val people = MetadataCategory.People
    private val dates = MetadataCategory.DateTime
    private val other = MetadataCategory.Other

    private val labels = mapOf("TIT1" to (other to MetadataLabel.GROUPING),
                               "TIT2" to (other to MetadataLabel.TITLE),
                               "TIT3" to (other to MetadataLabel.SUBTITLE),
                               "TALB" to (other to MetadataLabel.ALBUM),
                               "TRCK" to (other to MetadataLabel.TRACK_NUMBER),
                               "TPOS" to (other to MetadataLabel.DISC_NUMBER),
                               "TCON" to (other to MetadataLabel.GENRE),
                               "TPE1" to (people to MetadataLabel.ARTIST),
                               "TPE2" to (people to MetadataLabel.ALBUM_ARTIST),
                               "TPE3" to (people to MetadataLabel.PERFORMER),
                               "TPE4" to (people to MetadataLabel.PERFORMER),
                               "TCOM" to (people to MetadataLabel.COMPOSER),
                               "TEXT" to (people to MetadataLabel.LYRICIST),
                               "TOLY" to (people to MetadataLabel.ORIGINAL_ARTIST),
                               "TOPE" to (people to MetadataLabel.ORIGINAL_ARTIST),
                               "TCOP" to (people to MetadataLabel.COPYRIGHT),
                               "TOWN" to (people to MetadataLabel.OWNER),
                               "POPM" to (people to MetadataLabel.RATING_EMAIL),
                               "TENC" to (people to MetadataLabel.ENCODED_BY),
                               "TSSE" to (MetadataCategory.Software to MetadataLabel.SOFTWARE),
                               "TDRC" to (dates to MetadataLabel.RECORDING_DATE),
                               "TYER" to (dates to MetadataLabel.RECORDING_DATE),
                               "TDAT" to (dates to MetadataLabel.RECORDING_DATE),
                               "TIME" to (dates to MetadataLabel.RECORDING_DATE),
                               "TRDA" to (dates to MetadataLabel.RECORDING_DATE),
                               "TDRL" to (dates to MetadataLabel.RELEASE_DATE),
                               "TORY" to (dates to MetadataLabel.RELEASE_DATE),
                               "TDOR" to (dates to MetadataLabel.RELEASE_DATE),
                               "TDEN" to (dates to MetadataLabel.CREATION_TIME),
                               "TDTG" to (dates to MetadataLabel.MODIFICATION_TIME),
                               "APIC" to (MetadataCategory.Thumbnail to MetadataLabel.COVER_ART),
                               "GEOB" to (MetadataCategory.EmbeddedMedia to MetadataLabel.ATTACHED_FILE),
                               "PRIV" to (other to MetadataLabel.PRIVATE_DATA),
                               "COMM" to (other to MetadataLabel.COMMENT),
                               "USLT" to (other to MetadataLabel.LYRICS),
                               "SYLT" to (other to MetadataLabel.LYRICS),
                               "UFID" to (other to MetadataLabel.FILE_ID),
                               "MCDI" to (other to MetadataLabel.CD_ID),
                               "CHAP" to (other to MetadataLabel.CHAPTERS),
                               "CTOC" to (other to MetadataLabel.CHAPTERS))

    // APEv2's own key names. Keys missing here (and ffmpeg's, which are ID3 frame IDs) are matched as they are.
    private val apeKeys = mapOf("title" to "TIT2",
                                "subtitle" to "TIT3",
                                "artist" to "TPE1",
                                "album artist" to "TPE2",
                                "album" to "TALB",
                                "composer" to "TCOM",
                                "conductor" to "TPE3",
                                "track" to "TRCK",
                                "disc" to "TPOS",
                                "genre" to "TCON",
                                "year" to "TYER",
                                "record date" to "TDRC",
                                "comment" to "COMM",
                                "lyrics" to "USLT",
                                "copyright" to "TCOP",
                                "publisher" to "TPUB",
                                "encodedby" to "TENC",
                                "encoder" to "TSSE")

    private const val APE_COVER_PREFIX = "cover art"
    private const val DETAIL_SEPARATOR = ": "

    // endregion State

    // region Methods

    fun item(frame: Id3Frame,
             isKept: Boolean): MetadataItem {
        val detail = when (frame.id) {
            "APIC", "PRIV", "UFID", "CHAP", "CTOC" -> frame.description.orEmpty()
            else -> frame.value ?: frame.description.orEmpty()
        }
        return when {
            frame.id == "TXXX" -> MetadataItem(other, frame.description ?: MetadataLabel.TAG_FIELD, frame.value.orEmpty(), frame.size)
            frame.id.startsWith("W") -> MetadataItem(other, MetadataLabel.WEB_LINK, detail, frame.size)
            else -> item(frame.id, detail, frame.size, isKept)
        }
    }

    // A trailing-tag field. ID3v1, Enhanced TAG and Lyrics3 fields are keyed by frame ID; APE keys are the file's own.
    fun item(field: TagField,
             size: Long,
             isKept: Boolean): MetadataItem {
        val id = apeKeys[field.key.lowercase()] ?: if (field.key.lowercase().startsWith(APE_COVER_PREFIX)) "APIC" else field.key
        if (id in labels) {
            return item(id, field.value.orEmpty(), size, isKept)
        }
        return MetadataItem(other, field.key, field.value.orEmpty(), size)
    }

    private fun item(id: String,
                     detail: String,
                     size: Long,
                     isKept: Boolean): MetadataItem {
        val label = labels[id] ?: return MetadataItem(other, MetadataLabel.TAG_FIELD, listOf(id, detail).filter { it.isNotEmpty() }.joinToString(DETAIL_SEPARATOR), size)
        val category = if (isKept && id in mediaInfoFrames) MetadataCategory.MediaInfo else label.first
        return MetadataItem(category, label.second, detail, size)
    }

    // endregion Methods
}
