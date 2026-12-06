package com.prateekmahendrakar.metadatawiper.metadata.audiotag

/*
 * The 10-byte header of an ID3v2.2, 2.3 or 2.4 tag, or the matching v2.4 footer (`3DI`).
 * [bodyLength] excludes the header and the footer.
 */
data class Id3v2Header(val majorVersion: Int,
                       val revision: Int,
                       val flags: Int,
                       val bodyLength: Long) {

    // region State

    val hasFooter: Boolean
        get() = majorVersion == 4 && flags and FLAG_FOOTER != 0

    val totalLength: Long
        get() = SIZE + bodyLength + if (hasFooter) SIZE else 0

    val isUnsynchronised: Boolean
        get() = flags and FLAG_UNSYNCHRONISATION != 0

    val hasExtendedHeader: Boolean
        get() = majorVersion >= 3 && flags and FLAG_EXTENDED_HEADER != 0

    // v2.2 defined a compression flag but never a compression scheme, so such a tag can't be read.
    val isCompressed: Boolean
        get() = majorVersion == 2 && flags and FLAG_V22_COMPRESSION != 0

    // Undefined flags mean a revision we don't know, and it may lay frames out differently.
    val hasUnknownFlags: Boolean
        get() = flags and knownFlags(majorVersion).inv() and 0xFF != 0

    companion object {
        const val SIZE = 10

        private const val FLAG_UNSYNCHRONISATION = 0x80
        private const val FLAG_EXTENDED_HEADER = 0x40
        private const val FLAG_V22_COMPRESSION = 0x40
        private const val FLAG_EXPERIMENTAL = 0x20
        private const val FLAG_FOOTER = 0x10
        private const val UNKNOWN_REVISION = 0xFF

        private val headerSignature = "ID3".toByteArray(Charsets.US_ASCII)
        private val footerSignature = "3DI".toByteArray(Charsets.US_ASCII)

        // Null when the bytes at [offset] aren't a valid tag header.
        fun parse(bytes: ByteArray,
                  offset: Int = 0): Id3v2Header? = parse(bytes, offset, headerSignature)

        // Null when the bytes at [offset] aren't a valid v2.4 footer.
        fun parseFooter(bytes: ByteArray,
                        offset: Int = 0): Id3v2Header? {
            val footer = parse(bytes, offset, footerSignature) ?: return null
            return if (footer.hasFooter) footer else null
        }

        private fun parse(bytes: ByteArray,
                          offset: Int,
                          signature: ByteArray): Id3v2Header? {
            if (offset < 0 || bytes.size - offset < SIZE) {
                return null
            }
            if (signature.indices.any { bytes[offset + it] != signature[it] }) {
                return null
            }
            val majorVersion = bytes[offset + 3].toInt() and 0xFF
            val revision = bytes[offset + 4].toInt() and 0xFF
            if (majorVersion !in 2..4 || revision == UNKNOWN_REVISION) {
                return null
            }
            val bodyLength = Synchsafe.decode(bytes, offset + 6) ?: return null
            return Id3v2Header(majorVersion, revision, bytes[offset + 5].toInt() and 0xFF, bodyLength)
        }

        private fun knownFlags(majorVersion: Int): Int {
            return when (majorVersion) {
                2 -> FLAG_UNSYNCHRONISATION or FLAG_V22_COMPRESSION
                3 -> FLAG_UNSYNCHRONISATION or FLAG_EXTENDED_HEADER or FLAG_EXPERIMENTAL
                else -> FLAG_UNSYNCHRONISATION or FLAG_EXTENDED_HEADER or FLAG_EXPERIMENTAL or FLAG_FOOTER
            }
        }
    }

    // endregion State
}
