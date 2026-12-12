package com.prateekmahendrakar.metadatawiper.metadata.io

import org.junit.Test

class DiscardingOutputStreamTest {

    // region Methods

    @Test
    fun acceptsSingleBytesAndArrays() {
        DiscardingOutputStream.write(1)
        DiscardingOutputStream.write(byteArrayOf(1, 2, 3), 1, 2)
        DiscardingOutputStream.flush()
    }

    // endregion Methods
}
