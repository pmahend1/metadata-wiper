package com.prateekmahendrakar.metadatawiper.metadata

enum class FileFormat(val mimeType: String,
                      val extension: String,
                      val kind: MediaKind) {
    Jpeg("image/jpeg", "jpg", MediaKind.Image),
    Png("image/png", "png", MediaKind.Image),
    WebP("image/webp", "webp", MediaKind.Image),
    Heif("image/heic", "heic", MediaKind.Image),     // must match the extension, or SAF providers append ".heif" to the name
    Avif("image/avif", "avif", MediaKind.Image),
    Gif("image/gif", "gif", MediaKind.Image),
    Bmp("image/bmp", "bmp", MediaKind.Image),
    Tiff("image/tiff", "tif", MediaKind.Image),      // detected so we can say "unsupported", not "unknown"
    Mp4("video/mp4", "mp4", MediaKind.Video),
    QuickTime("video/quicktime", "mov", MediaKind.Video),
    ThreeGpp("video/3gpp", "3gp", MediaKind.Video),
    Matroska("video/x-matroska", "mkv", MediaKind.Video),
    WebM("video/webm", "webm", MediaKind.Video),
    Avi("video/x-msvideo", "avi", MediaKind.Video),
    MpegTs("video/mp2t", "ts", MediaKind.Video),
    MpegPs("video/mpeg", "mpg", MediaKind.Video),
    Mp3("audio/mpeg", "mp3", MediaKind.Audio),       // also MP2
    Aac("audio/aac", "aac", MediaKind.Audio),        // ADTS stream
    M4a("audio/mp4", "m4a", MediaKind.Audio),
    Flac("audio/flac", "flac", MediaKind.Audio),
    Ogg("audio/ogg", "ogg", MediaKind.Audio),        // Vorbis; other Ogg codecs are refused by the handler
    Opus("audio/ogg", "opus", MediaKind.Audio),
    Wav("audio/wav", "wav", MediaKind.Audio),        // also RF64 and BW64
    Amr("audio/amr", "amr", MediaKind.Audio),
    AmrWb("audio/amr-wb", "awb", MediaKind.Audio),
    Pdf("application/pdf", "pdf", MediaKind.Document),
    Unknown("application/octet-stream", "", MediaKind.Unknown)
}
