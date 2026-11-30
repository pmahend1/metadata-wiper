package com.prateekmahendrakar.metadatawiper.metadata.audiotag

// ID3's 7-bits-per-byte integers, which can't contain a false MPEG sync (0xFF followed by 0xE0 or more).
object Synchsafe {

    // region Methods

    // Null when a byte has its top bit set: the value isn't synchsafe.
    fun decode(bytes: ByteArray,
               offset: Int = 0,
               count: Int = 4): Long? {
        if (offset < 0 || count < 0 || bytes.size - offset < count) {
            return null
        }
        var value = 0L
        for (index in offset until offset + count) {
            val byte = bytes[index].toInt() and 0xFF
            if (byte and 0x80 != 0) {
                return null
            }
            value = (value shl 7) or byte.toLong()
        }
        return value
    }

    // endregion Methods
}
