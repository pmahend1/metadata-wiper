package com.prateekmahendrakar.metadatawiper.metadata.io

/*
 * One edit a shrinking strip makes: [span] is left out of the output and [replacement] is
 * written in its place. An empty replacement cuts the span; an empty span inserts the
 * replacement before the byte at its start.
 */
class Splice(val span: FileSpan,
             val replacement: ByteArray = ByteArray(0)) {

    // region State

    val lengthChange: Long
        get() = replacement.size - span.length

    // endregion State
}
