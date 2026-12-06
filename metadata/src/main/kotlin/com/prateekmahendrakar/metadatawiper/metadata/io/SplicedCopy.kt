package com.prateekmahendrakar.metadatawiper.metadata.io

import java.io.OutputStream

/*
 * The output side of every strip that cuts: copy the input to [output], applying each splice.
 * Audio containers hold no absolute offsets, so nothing has to stay in place and cover art
 * can leave the file for real. Splices must be sorted and must not overlap.
 */
object SplicedCopy {

    // region Methods

    fun write(reader: BinaryReader,
              output: OutputStream,
              splices: List<Splice>) {
        requireValid(reader.size, splices)

        var position = 0L
        for (splice in splices) {
            reader.copyTo(output, position, splice.span.start)
            output.write(splice.replacement)
            position = splice.span.end
        }
        reader.copyTo(output, position, reader.size)
    }

    // Lets a container write its new total size in a header before the copy reaches it.
    fun outputLength(inputLength: Long,
                     splices: List<Splice>): Long {
        requireValid(inputLength, splices)
        return inputLength + splices.sumOf { it.lengthChange }
    }

    private fun requireValid(inputLength: Long,
                             splices: List<Splice>) {
        var position = 0L
        for (splice in splices) {
            require(splice.span.start >= position && splice.span.end >= splice.span.start) { "Splices must be sorted and must not overlap" }
            require(splice.span.end <= inputLength) { "A splice ends at ${splice.span.end}, past the end of the file ($inputLength bytes)" }
            position = splice.span.end
        }
    }

    // endregion Methods
}
