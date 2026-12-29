package com.prateekmahendrakar.metadatawiper.metadata

enum class MetadataWarningKind {
    // An EXIF block that can't be parsed: its contents can't be listed, but it's still removed.
    DamagedExif,

    // An ID3 or APE tag that can't be parsed: its contents can't all be listed, but it's still removed.
    DamagedTag,

    // HEIF thumbnails stay, because removing them can stop the image from opening.
    ThumbnailKept,

    // Depth maps, HDR gain maps and other auxiliary images apart from alpha.
    AuxiliaryImagesKept,

    // Subtitles are content, but some drones write per-frame GPS into a subtitle track.
    SubtitleTracksKept,
    ChaptersKept,

    // Matroska fonts that styled subtitles need. Their file names are blanked.
    FontAttachmentsKept,

    // Bytes in `mdat` that no track references, in a file with other structures that might. Its one type is the size in bytes.
    UnreferencedDataKept,
    UnknownBoxesKept,
    UnknownItemTypesKept,
    UnknownPropertiesKept,
    UnknownTracksKept,
    UnknownElementsKept,

    // Video that can hold a date, position or device in its frames, but couldn't be read for it. Its types are the codecs.
    VideoStreamNotChecked,

    // HEIF pictures whose own data can hold metadata, but couldn't be read or cleaned. Its types are the item types.
    PictureDataNotChecked,

    // An XFA form in a PDF, whose packets can hold creation times and IDs.
    XfaFormKept,

    // PDF images whose own metadata wasn't checked: JPEG 2000 files, filter chains, JPEGs that can't be parsed. Its one type is the count.
    ImageMetadataNotChecked,

    // Files attached to a PDF: kept as content, with whatever metadata they hold.
    AttachmentsKept
}
