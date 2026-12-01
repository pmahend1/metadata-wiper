package com.prateekmahendrakar.metadatawiper.metadata.flac

import com.prateekmahendrakar.metadatawiper.metadata.io.FileSpan

// One metadata block: [span] covers its 4-byte header and its data, as absolute file offsets.
data class FlacBlock(val type: Int,
                     val span: FileSpan,
                     val isLast: Boolean) {

    // region State

    val dataStart: Long
        get() = span.start + FlacBlockReader.BLOCK_HEADER_SIZE

    val dataLength: Long
        get() = span.length - FlacBlockReader.BLOCK_HEADER_SIZE

    // endregion State
}
