package com.prateekmahendrakar.metadatawiper.metadata.flac

// What a strip does with one block: copy it ([keep]), write [replacement] as its data, or, with neither, cut it.
class FlacBlockOutcome(val block: FlacBlock,
                       val keep: Boolean,
                       val replacement: ByteArray? = null)
