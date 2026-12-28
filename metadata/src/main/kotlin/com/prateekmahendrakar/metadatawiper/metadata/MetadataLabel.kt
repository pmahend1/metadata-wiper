package com.prateekmahendrakar.metadatawiper.metadata

/*
 * Every fixed label a handler gives a MetadataItem. They're stable identifiers, not display
 * text: the app maps each one to a translated string, and its tests check that none is missed.
 * Labels taken from the file itself (PNG text keywords, ID3 `TXXX` descriptions, APE keys)
 * aren't listed.
 */
object MetadataLabel {

    // region State

    const val EXIF_BLOCK = "EXIF block"
    const val XMP = "XMP"
    const val EXTENDED_XMP = "Extended XMP"
    const val MULTI_PICTURE_INDEX = "Multi-picture index"
    const val FLASHPIX_DATA = "FlashPix data"
    const val IPTC_PHOTOSHOP = "IPTC / Photoshop"
    const val APPLICATION_SEGMENT = "Application segment"
    const val JFIF_EXTENSION_THUMBNAIL = "JFIF extension thumbnail"
    const val JFIF_THUMBNAIL = "JFIF thumbnail"
    const val COMMENT = "Comment"
    const val ICC_PROFILE = "ICC profile"
    const val TRAILING_DATA = "Data after end of image"
    const val IMAGE_DESCRIPTION_PROPERTY = "Image description"
    const val ALTERNATIVE_TEXT = "Alternative text"
    const val CREATION_TIME = "Creation time"
    const val MODIFICATION_TIME = "Modification time"
    const val TIMESTAMP = "Timestamp"
    const val MOTION_PHOTO_VIDEO = "Motion photo video"
    const val UNKNOWN_BOX = "Unknown box"
    const val XML_METADATA = "XML metadata"
    const val LINKED_DATA = "Linked data"
    const val REGION_ANNOTATIONS = "Region annotations"
    const val ITEM_NAMES = "Item names"
    const val EMBEDDED_DATA = "Embedded data"
    const val ANCILLARY_CHUNK = "Ancillary chunk"
    const val TEXT = "Text"
    const val EXTENSION = "Extension"
    const val APPLICATION_EXTENSION = "Application extension"
    const val UNKNOWN_CHUNK = "Unknown chunk"
    const val LINKED_PROFILE_PATH = "Linked color profile path"
    const val GPS = "GPS"
    const val ORIENTATION = "Orientation"
    const val THUMBNAIL = "Thumbnail"
    const val MAKER_NOTE = "MakerNote"
    const val USER_COMMENT = "UserComment"
    const val IMAGE_DESCRIPTION = "ImageDescription"
    const val MAKE = "Make"
    const val MODEL = "Model"
    const val SOFTWARE = "Software"
    const val DATE_TIME = "DateTime"
    const val ARTIST = "Artist"
    const val HOST_COMPUTER = "HostComputer"
    const val COPYRIGHT = "Copyright"
    const val DATE_TIME_ORIGINAL = "DateTimeOriginal"
    const val DATE_TIME_DIGITIZED = "DateTimeDigitized"
    const val IMAGE_UNIQUE_ID = "ImageUniqueID"
    const val CAMERA_OWNER_NAME = "CameraOwnerName"
    const val BODY_SERIAL_NUMBER = "BodySerialNumber"
    const val LENS_MAKE = "LensMake"
    const val LENS_MODEL = "LensModel"
    const val LENS_SERIAL_NUMBER = "LensSerialNumber"
    const val TITLE = "Title"
    const val COMPRESSOR_NAME = "Compressor name"
    const val TRACK_TIMESTAMPS = "Track timestamps"
    const val VENDOR_DATA = "Vendor data"
    const val LEFTOVER_DATA = "Leftover data"
    const val SAMSUNG_TRAILER = "Samsung trailer"
    const val TELEMETRY_TRACK = "Telemetry track"
    const val TIMECODE = "Timecode"
    const val UNREFERENCED_DATA = "Unreferenced data"
    const val TRACK_NAME = "Track name"
    const val FILE_NAME = "File name"
    const val SEGMENT_ID = "Segment ID"
    const val ATTACHED_FILE = "Attached file"
    const val TAGS = "Tags"
    const val UNKNOWN_ELEMENT = "Unknown element"
    const val RECORDING_DATA = "Recording data"
    const val ENCODER_SETTINGS = "Encoder settings"
    const val STREAM_USER_DATA = "Stream user data"
    const val ALBUM = "Album"
    const val ALBUM_ARTIST = "Album artist"
    const val COMPOSER = "Composer"
    const val LYRICIST = "Lyricist"
    const val PERFORMER = "Performer"
    const val ORIGINAL_ARTIST = "Original artist"
    const val GROUPING = "Grouping"
    const val SUBTITLE = "Subtitle"
    const val TRACK_NUMBER = "Track number"
    const val DISC_NUMBER = "Disc number"
    const val GENRE = "Genre"
    const val COVER_ART = "Cover art"
    const val OWNER = "Owner"
    const val RATING_EMAIL = "Rating email"
    const val PURCHASER_ACCOUNT = "Purchaser account"
    const val PURCHASE_DATE = "Purchase date"
    const val STORE_ID = "Store ID"
    const val RECORDING_DATE = "Recording date"
    const val RELEASE_DATE = "Release date"
    const val ENCODED_BY = "Encoded by"
    const val LYRICS = "Lyrics"
    const val WEB_LINK = "Web link"
    const val PRIVATE_DATA = "Private data"
    const val FILE_ID = "File ID"
    const val CD_ID = "CD identifier"
    const val CHAPTERS = "Chapters"
    const val TAG_FIELD = "Tag field"
    const val AFTER_AUDIO = "Data after the audio"
    const val AUTHOR = "Author"
    const val CREATOR_TOOL = "Creator tool"
    const val PRODUCER = "Producer"
    const val SUBJECT = "Subject"
    const val KEYWORDS = "Keywords"
    const val DOCUMENT_ID = "Document ID"
    const val EDIT_HISTORY = "Edit history"
    const val EARLIER_VERSIONS = "Earlier versions"
    const val PRIVATE_APPLICATION_DATA = "Private application data"
    const val PAGE_THUMBNAILS = "Page thumbnails"
    const val COMMENT_AUTHOR = "Comment author"
    const val COMMENT_DATES = "Comment dates"
    const val PHOTO_METADATA = "Photo metadata"
    const val END_OF_FILE_DATA = "Data after end of file"
    const val ORIGINATOR = "Originator"
    const val ORIGINATOR_REFERENCE = "Originator reference"
    const val UMID = "UMID"
    const val CUE_LABELS = "Cue labels"
    const val BROADCAST_INFO = "Broadcast information"

    val all = listOf(EXIF_BLOCK,
                     XMP,
                     EXTENDED_XMP,
                     MULTI_PICTURE_INDEX,
                     FLASHPIX_DATA,
                     IPTC_PHOTOSHOP,
                     APPLICATION_SEGMENT,
                     JFIF_EXTENSION_THUMBNAIL,
                     JFIF_THUMBNAIL,
                     COMMENT,
                     ICC_PROFILE,
                     TRAILING_DATA,
                     IMAGE_DESCRIPTION_PROPERTY,
                     ALTERNATIVE_TEXT,
                     CREATION_TIME,
                     MODIFICATION_TIME,
                     TIMESTAMP,
                     MOTION_PHOTO_VIDEO,
                     UNKNOWN_BOX,
                     XML_METADATA,
                     LINKED_DATA,
                     REGION_ANNOTATIONS,
                     ITEM_NAMES,
                     EMBEDDED_DATA,
                     ANCILLARY_CHUNK,
                     TEXT,
                     EXTENSION,
                     APPLICATION_EXTENSION,
                     UNKNOWN_CHUNK,
                     LINKED_PROFILE_PATH,
                     GPS,
                     ORIENTATION,
                     THUMBNAIL,
                     MAKER_NOTE,
                     USER_COMMENT,
                     IMAGE_DESCRIPTION,
                     MAKE,
                     MODEL,
                     SOFTWARE,
                     DATE_TIME,
                     ARTIST,
                     HOST_COMPUTER,
                     COPYRIGHT,
                     DATE_TIME_ORIGINAL,
                     DATE_TIME_DIGITIZED,
                     IMAGE_UNIQUE_ID,
                     CAMERA_OWNER_NAME,
                     BODY_SERIAL_NUMBER,
                     LENS_MAKE,
                     LENS_MODEL,
                     LENS_SERIAL_NUMBER,
                     TITLE,
                     COMPRESSOR_NAME,
                     TRACK_TIMESTAMPS,
                     VENDOR_DATA,
                     LEFTOVER_DATA,
                     SAMSUNG_TRAILER,
                     TELEMETRY_TRACK,
                     TIMECODE,
                     UNREFERENCED_DATA,
                     TRACK_NAME,
                     FILE_NAME,
                     SEGMENT_ID,
                     ATTACHED_FILE,
                     TAGS,
                     UNKNOWN_ELEMENT,
                     RECORDING_DATA,
                     ENCODER_SETTINGS,
                     STREAM_USER_DATA,
                     ALBUM,
                     ALBUM_ARTIST,
                     COMPOSER,
                     LYRICIST,
                     PERFORMER,
                     ORIGINAL_ARTIST,
                     GROUPING,
                     SUBTITLE,
                     TRACK_NUMBER,
                     DISC_NUMBER,
                     GENRE,
                     COVER_ART,
                     OWNER,
                     RATING_EMAIL,
                     PURCHASER_ACCOUNT,
                     PURCHASE_DATE,
                     STORE_ID,
                     RECORDING_DATE,
                     RELEASE_DATE,
                     ENCODED_BY,
                     LYRICS,
                     WEB_LINK,
                     PRIVATE_DATA,
                     FILE_ID,
                     CD_ID,
                     CHAPTERS,
                     TAG_FIELD,
                     AFTER_AUDIO,
                     AUTHOR,
                     CREATOR_TOOL,
                     PRODUCER,
                     SUBJECT,
                     KEYWORDS,
                     DOCUMENT_ID,
                     EDIT_HISTORY,
                     EARLIER_VERSIONS,
                     PRIVATE_APPLICATION_DATA,
                     PAGE_THUMBNAILS,
                     COMMENT_AUTHOR,
                     COMMENT_DATES,
                     PHOTO_METADATA,
                     END_OF_FILE_DATA,
                     ORIGINATOR,
                     ORIGINATOR_REFERENCE,
                     UMID,
                     CUE_LABELS,
                     BROADCAST_INFO)

    // endregion State
}
