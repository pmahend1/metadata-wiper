package com.prateekmahendrakar.metadatawiper.metadata.pdf

import java.io.OutputStream

// Discards what's written and counts it.
class CountingOutput : OutputStream() {

    // region State

    var count = 0L
        private set

    // endregion State

    // region Methods

    override fun write(byte: Int) {
        count++
    }

    override fun write(bytes: ByteArray,
                       offset: Int,
                       length: Int) {
        count += length
    }

    // endregion Methods
}
