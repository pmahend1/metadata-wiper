package com.prateekmahendrakar.metadatawiper.metadata.mpegaudio

// Silent MPEG audio and ADTS frames for tests: a valid header, then zeros to the frame length.
object AudioFrames {

    // region Methods

    // MPEG-1 Layer III, 128 kbit/s, 44.1 kHz, joint stereo: 417 bytes, 418 with padding.
    fun mp3(hasPadding: Boolean = false): ByteArray {
        val header = byteArrayOf(0xFF.toByte(), 0xFB.toByte(), if (hasPadding) 0x92.toByte() else 0x90.toByte(), 0x64)
        return header.copyOf(if (hasPadding) 418 else 417)
    }

    fun mp3Stream(frameCount: Int): ByteArray = (0 until frameCount).fold(ByteArray(0)) { all, index -> all + mp3(hasPadding = index % 2 == 1) }

    // AAC LC, 44.1 kHz, stereo, no CRC.
    fun adts(frameLength: Int = 64): ByteArray {
        val header = byteArrayOf(0xFF.toByte(),
                                 0xF1.toByte(),
                                 0x50,
                                 (0x80 or (frameLength shr 11 and 0x3)).toByte(),
                                 (frameLength shr 3).toByte(),
                                 ((frameLength and 0x7) shl 5 or 0x1F).toByte(),
                                 0xFC.toByte())
        return header.copyOf(frameLength)
    }

    fun adtsStream(frameCount: Int): ByteArray = (0 until frameCount).fold(ByteArray(0)) { all, index -> all + adts(64 + index) }

    // endregion Methods
}
