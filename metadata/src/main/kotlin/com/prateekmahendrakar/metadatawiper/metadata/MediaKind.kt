package com.prateekmahendrakar.metadatawiper.metadata

// What a format holds. The app picks the verifier, the tile and the share MIME family from it.
enum class MediaKind {
    Image,
    Video,
    Audio,
    Document,
    Unknown
}
