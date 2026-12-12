package com.prateekmahendrakar.metadatawiper.metadata.io

import java.nio.channels.SeekableByteChannel

// A file that reports [reportedSize] but holds only [bytes], as one cut short while it's read does.
class ShortChannel(bytes: ByteArray,
                   private val reportedSize: Long) : SeekableByteChannel by ByteArrayChannel(bytes) {

    // region Methods

    override fun size(): Long = reportedSize

    // endregion Methods
}
