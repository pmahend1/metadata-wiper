package com.prateekmahendrakar.metadatawiper.metadata.pdf

// What a PDF stream means for metadata inside images.
enum class PdfImageKind {
    NotAnImage,

    // A plain JPEG, whose own metadata the writer removes.
    Jpeg,

    // Can hold metadata this app doesn't read: a JPEG 2000 file, or a JPEG inside a filter chain.
    Unchecked,

    // Raw samples or a bare JPEG 2000 codestream, with nowhere to keep metadata.
    WithoutMetadata
}
