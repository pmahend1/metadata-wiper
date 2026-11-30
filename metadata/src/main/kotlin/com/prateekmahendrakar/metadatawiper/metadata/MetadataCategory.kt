package com.prateekmahendrakar.metadatawiper.metadata

enum class MetadataCategory {
    Location,
    Device,
    DateTime,
    People,
    Software,
    Thumbnail,
    EmbeddedMedia,
    ColorProfile,
    Orientation,

    // Title, artist, album, track, genre and cover art: what a song or movie is, not who had it.
    MediaInfo,
    Other
}