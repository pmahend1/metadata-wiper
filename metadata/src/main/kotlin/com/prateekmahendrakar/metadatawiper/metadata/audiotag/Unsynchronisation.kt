package com.prateekmahendrakar.metadatawiper.metadata.audiotag

// ID3 unsynchronisation puts a 0x00 after every 0xFF, so old players never see a frame sync inside a tag.
object Unsynchronisation {

    // region Methods

    fun reverse(bytes: ByteArray): ByteArray {
        val output = ByteArray(bytes.size)
        var length = 0
        var index = 0
        while (index < bytes.size) {
            output[length++] = bytes[index]
            if (bytes[index] == 0xFF.toByte() && index + 1 < bytes.size && bytes[index + 1] == 0.toByte()) {
                index++
            }
            index++
        }
        return output.copyOf(length)
    }

    // endregion Methods
}
