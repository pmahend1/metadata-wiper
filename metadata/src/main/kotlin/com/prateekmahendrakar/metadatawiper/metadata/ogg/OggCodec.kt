package com.prateekmahendrakar.metadatawiper.metadata.ogg

/*
 * The Ogg codecs this app can clean, told apart by the identification packet. [headerPacketCount]
 * counts that packet too: Vorbis follows it with a comment and a setup header, Opus with
 * only its tags. A Vorbis comment ends with a framing bit, which [commentSuffix] holds.
 */
enum class OggCodec(private val identificationPrefix: String,
                    val commentPrefix: String,
                    val commentSuffix: ByteArray,
                    val headerPacketCount: Int) {
    Vorbis("\u0001vorbis", "\u0003vorbis", byteArrayOf(1), 3),
    Opus("OpusHead", "OpusTags", ByteArray(0), 2);

    // region Methods

    companion object {

        fun of(identification: ByteArray): OggCodec? = entries.firstOrNull { startsWith(identification, it.identificationPrefix) }

        private fun startsWith(packet: ByteArray,
                               prefix: String): Boolean {
            val bytes = prefix.toByteArray(Charsets.ISO_8859_1)
            return packet.size >= bytes.size && bytes.indices.all { packet[it] == bytes[it] }
        }
    }

    fun isComment(packet: ByteArray): Boolean = startsWith(packet, commentPrefix)

    // endregion Methods
}
