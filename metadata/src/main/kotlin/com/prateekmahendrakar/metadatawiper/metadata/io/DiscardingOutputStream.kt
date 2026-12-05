package com.prateekmahendrakar.metadatawiper.metadata.io

import java.io.OutputStream

// OutputStream.nullOutputStream() only exists from Android 13, and the app supports Android 8.
object DiscardingOutputStream : OutputStream() {

    // region Methods

    override fun write(byte: Int) {
    }

    override fun write(bytes: ByteArray,
                       offset: Int,
                       length: Int) {
    }

    // endregion Methods
}
