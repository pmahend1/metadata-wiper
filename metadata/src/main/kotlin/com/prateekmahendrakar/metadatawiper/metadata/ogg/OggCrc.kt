package com.prateekmahendrakar.metadatawiper.metadata.ogg

// Ogg's page checksum: CRC-32 with the polynomial 0x04C11DB7, not reflected, zero start and no final XOR.
object OggCrc {

    // region State

    private const val POLYNOMIAL = 0x04C11DB7
    private const val TOP_BIT = 1 shl 31
    private const val CRC_SIZE = 4

    private val table = IntArray(256) { index ->
        var remainder = index shl 24
        repeat(8) {
            remainder = if (remainder and TOP_BIT != 0) (remainder shl 1) xor POLYNOMIAL else remainder shl 1
        }
        remainder
    }

    // endregion State

    // region Methods

    fun of(bytes: ByteArray): Int {
        var crc = 0
        for (byte in bytes) {
            crc = (crc shl 8) xor table[(crc ushr 24) xor (byte.toInt() and 0xFF)]
        }
        return crc
    }

    // A page's CRC is taken with its own CRC field zeroed.
    fun ofPage(pageBytes: ByteArray): Int {
        val zeroed = pageBytes.copyOf()
        zeroed.fill(0, OggPage.CRC_OFFSET, OggPage.CRC_OFFSET + CRC_SIZE)
        return of(zeroed)
    }

    // endregion Methods
}
