package com.prateekmahendrakar.metadatawiper.wipe

import com.prateekmahendrakar.metadatawiper.metadata.MediaKind

/*
 * Images, video and audio come out no larger than they went in (bar a minimal EXIF, which the
 * headroom covers). A cleaned PDF is written afresh, and re-serialized dictionaries and
 * recompressed object streams can make it a little larger than the original.
 */
object WipeSpace {

    // region State

    private const val MIN_HEADROOM_BYTES = 8L * 1024 * 1024
    private const val MAX_HEADROOM_BYTES = 64L * 1024 * 1024
    private const val HEADROOM_DIVISOR = 4L
    private const val DOCUMENT_GROWTH_DIVISOR = 10L
    private const val DOCUMENT_GROWTH_BYTES = 1024L * 1024

    // endregion State

    // region Methods

    fun maxOutputSize(kind: MediaKind,
                      inputSize: Long): Long {
        if (kind == MediaKind.Document) {
            return inputSize + inputSize / DOCUMENT_GROWTH_DIVISOR + DOCUMENT_GROWTH_BYTES
        }
        return inputSize
    }

    // Scaled to the largest file, so a few small files don't ask for the 64 MB a large video gets.
    private fun headroom(largestOutputSize: Long): Long = (largestOutputSize / HEADROOM_DIVISOR).coerceIn(MIN_HEADROOM_BYTES, MAX_HEADROOM_BYTES)

    fun neededFor(kind: MediaKind,
                  inputSize: Long): Long = maxOutputSize(kind, inputSize).let { it + headroom(it) }

    // Each temp copy is deleted before the next file starts, so only the largest one counts.
    fun neededToSave(outputSizes: List<Long>): Long = outputSizes.maxOrNull()?.let { it + headroom(it) } ?: 0L

    // Cleaned copies stay in the cache until the share is done, so they add up.
    fun neededToShare(outputSizes: List<Long>): Long {
        val largest = outputSizes.maxOrNull() ?: return 0L
        return outputSizes.sum() + headroom(largest)
    }

    // endregion Methods
}
