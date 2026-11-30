package com.prateekmahendrakar.metadatawiper.metadata.pdf

enum class PdfTestLayout {
    // A classic `xref` table and `trailer`.
    Table,

    // An xref stream, Flate-compressed with the PNG Up predictor.
    Stream,

    // Every object that isn't a stream goes into one object stream, with an xref stream.
    ObjectStreams,

    // A table for the plain objects, and `/XRefStm` pointing at a stream for the compressed ones.
    Hybrid,

    // No cross-reference and no `startxref`, so the reader has to reconstruct.
    None
}
