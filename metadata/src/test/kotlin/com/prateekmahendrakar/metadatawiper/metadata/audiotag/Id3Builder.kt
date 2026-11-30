package com.prateekmahendrakar.metadatawiper.metadata.audiotag

import java.io.ByteArrayOutputStream

// Builds ID3v2 tags for tests, including the layouts real taggers get wrong.
object Id3Builder {

    // region State

    const val LATIN1 = 0
    const val UTF16 = 1
    const val UTF16BE = 2
    const val UTF8 = 3

    const val FLAG_UNSYNCHRONISATION = 0x80
    const val FLAG_EXTENDED_HEADER = 0x40
    const val FLAG_FOOTER = 0x10

    // endregion State

    // region Methods

    /*
     * A whole tag. [unsynchronise] applies tag-wide unsynchronisation to the body (v2.2 and
     * v2.3 style) and sets the flag; [extendedHeader] goes in front of the frames, size field
     * included, and sets its flag.
     */
    fun tag(frames: List<ByteArray>,
            majorVersion: Int = 4,
            flags: Int = 0,
            padding: Int = 0,
            extendedHeader: ByteArray? = null,
            unsynchronise: Boolean = false): ByteArray {
        var body = (extendedHeader ?: ByteArray(0)) + concat(frames) + ByteArray(padding)
        var tagFlags = flags
        if (extendedHeader != null) {
            tagFlags = tagFlags or FLAG_EXTENDED_HEADER
        }
        if (unsynchronise) {
            body = unsynchronised(body)
            tagFlags = tagFlags or FLAG_UNSYNCHRONISATION
        }
        val header = ascii("ID3") + byteArrayOf(majorVersion.toByte(), 0, tagFlags.toByte()) + synchsafe(body.size.toLong())
        val footer = if (tagFlags and FLAG_FOOTER != 0) ascii("3DI") + header.copyOfRange(3, 10) else ByteArray(0)
        return header + body + footer
    }

    // A frame with the size field each version uses; [plainSize] writes a v2.4 size the way iTunes did.
    fun frame(id: String,
              payload: ByteArray,
              majorVersion: Int = 4,
              flags: Int = 0,
              plainSize: Boolean = false): ByteArray {
        if (majorVersion == 2) {
            val size = payload.size
            return ascii(id) + byteArrayOf((size shr 16).toByte(), (size shr 8).toByte(), size.toByte()) + payload
        }
        val size = if (majorVersion == 4 && plainSize == false) synchsafe(payload.size.toLong()) else u32(payload.size.toLong())
        return ascii(id) + size + byteArrayOf((flags shr 8).toByte(), flags.toByte()) + payload
    }

    fun textFrame(id: String,
                  text: String,
                  majorVersion: Int = 4,
                  encoding: Int = if (majorVersion == 4) UTF8 else LATIN1): ByteArray {
        return frame(id, byteArrayOf(encoding.toByte()) + encoded(text, encoding), majorVersion)
    }

    // A string in one of ID3's four encodings, with its terminator.
    fun terminated(text: String,
                   encoding: Int): ByteArray {
        val terminator = if (encoding == UTF16 || encoding == UTF16BE) ByteArray(2) else ByteArray(1)
        return encoded(text, encoding) + terminator
    }

    fun encoded(text: String,
                encoding: Int): ByteArray {
        return when (encoding) {
            LATIN1 -> text.toByteArray(Charsets.ISO_8859_1)
            UTF16 -> byteArrayOf(0xFF.toByte(), 0xFE.toByte()) + text.toByteArray(Charsets.UTF_16LE)
            UTF16BE -> text.toByteArray(Charsets.UTF_16BE)
            else -> text.toByteArray(Charsets.UTF_8)
        }
    }

    fun latin1(text: String): ByteArray = terminated(text, LATIN1)

    fun synchsafe(value: Long): ByteArray = ByteArray(4) { ((value shr (7 * (3 - it))) and 0x7F).toByte() }

    fun u32(value: Long): ByteArray = ByteArray(4) { (value shr (8 * (3 - it))).toByte() }

    fun ascii(text: String): ByteArray = text.toByteArray(Charsets.US_ASCII)

    // Every 0xFF gets a 0x00 after it, which is what taggers do and always reverses cleanly.
    private fun unsynchronised(bytes: ByteArray): ByteArray {
        val output = ByteArrayOutputStream()
        for (byte in bytes) {
            output.write(byte.toInt())
            if (byte == 0xFF.toByte()) {
                output.write(0)
            }
        }
        return output.toByteArray()
    }

    private fun concat(parts: List<ByteArray>): ByteArray = parts.fold(ByteArray(0)) { all, part -> all + part }

    // endregion Methods
}
