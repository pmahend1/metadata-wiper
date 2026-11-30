package com.prateekmahendrakar.metadatawiper.metadata.pdf

// Bounds on what a file can make the reader do, against damaged and hostile files.
object PdfLimits {

    // region State

    const val MAX_OBJECTS = 8_000_000
    const val MAX_XREF_SECTIONS = 10_000

    // References that point at references; real files never chain more than one or two.
    const val MAX_REFERENCE_CHAIN = 32

    // endregion State
}
