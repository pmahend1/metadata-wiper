package com.prateekmahendrakar.metadatawiper.metadata.mpeg

// What a stream's descriptors in the program map say it holds.
enum class StreamLabel {

    // SMPTE KLV, which drones use for telemetry.
    Klv,

    // A codec with its own descriptor or registration: sound, subtitles, teletext or AV1.
    KnownMedia,

    None
}
