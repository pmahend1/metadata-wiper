package com.prateekmahendrakar.metadatawiper.metadata.audiotag

enum class TrailingTagKind {
    Id3v1,

    // 227 bytes in front of an ID3v1 tag (`TAG+`), with longer title, artist and album fields.
    EnhancedTag,
    Ape,
    Lyrics3v1,
    Lyrics3v2,

    // A v2.4 tag at the end of the file, found by its `3DI` footer.
    Id3v2
}
