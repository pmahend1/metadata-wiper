package com.prateekmahendrakar.metadatawiper.metadata.png

object PngChunkType {
    const val IHDR = "IHDR"
    const val PLTE = "PLTE"
    const val IDAT = "IDAT"
    const val IEND = "IEND"

    const val ICCP = "iCCP"
    const val EXIF = "eXIf"
    const val TIME = "tIME"
    const val TEXT = "tEXt"
    const val COMPRESSED_TEXT = "zTXt"
    const val INTERNATIONAL_TEXT = "iTXt"

    const val FRAME_DATA = "fdAT"

    /*
     * Rendering hints and APNG animation control, with the longest each can be. None of them
     * describe where or by whom, and decoders ignore one that's longer, so it holds something else.
     */
    val maxLengths = mapOf("tRNS" to 256L, "gAMA" to 4L, "cHRM" to 32L, "sRGB" to 1L, "sBIT" to 4L, "cICP" to 4L, "mDCV" to 24L,
                           "cLLI" to 8L, "pHYs" to 9L, "bKGD" to 6L, "acTL" to 8L, "fcTL" to 26L)
}
