package com.prateekmahendrakar.metadatawiper.metadata.pdf

enum class PdfTokenKind {
    Number,
    Name,
    LiteralString,
    HexString,

    // Any other run of regular characters: true, false, null, obj, R, stream, xref, trailer…
    Keyword,
    ArrayStart,
    ArrayEnd,
    DictionaryStart,
    DictionaryEnd,
    EndOfFile
}
