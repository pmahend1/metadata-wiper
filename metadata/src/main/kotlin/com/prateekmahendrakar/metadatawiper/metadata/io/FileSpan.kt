package com.prateekmahendrakar.metadatawiper.metadata.io

// Absolute file offsets; [end] is exclusive.
data class FileSpan(val start: Long,
                    val end: Long) {

    // region State

    val length: Long
        get() = end - start

    companion object {

        // Sorted by start, with overlapping and touching spans joined into one.
        fun merged(spans: List<FileSpan>): List<FileSpan> {
            val joined = mutableListOf<FileSpan>()
            for (span in spans.sortedBy { it.start }) {
                val last = joined.lastOrNull()
                if (last != null && span.start <= last.end) {
                    joined[joined.lastIndex] = FileSpan(last.start, maxOf(last.end, span.end))
                } else {
                    joined += span
                }
            }
            return joined
        }

        // What's in [container] but in none of [used], which has to be merged.
        fun gaps(container: FileSpan,
                 used: List<FileSpan>): List<FileSpan> {
            val gaps = mutableListOf<FileSpan>()
            var position = container.start
            for (span in used.filter { it.overlaps(container) }) {
                if (span.start > position) {
                    gaps += FileSpan(position, span.start)
                }
                position = maxOf(position, span.end)
            }
            if (position < container.end) {
                gaps += FileSpan(position, container.end)
            }
            return gaps
        }

        // Bytes [from, to) of a payload stored in [pieces], in order, as spans of the file.
        fun slice(pieces: List<FileSpan>,
                  from: Long,
                  to: Long): List<FileSpan> {
            val spans = mutableListOf<FileSpan>()
            var pieceStart = 0L
            for (piece in pieces) {
                val start = maxOf(from, pieceStart)
                val end = minOf(to, pieceStart + piece.length)
                if (start < end) {
                    spans += FileSpan(piece.start + start - pieceStart, piece.start + end - pieceStart)
                }
                pieceStart += piece.length
            }
            return spans
        }

        // The first of [sorted] (by start) that any of [others] overlaps. A sweep, because a long video has a million chunks.
        fun firstOverlap(sorted: List<FileSpan>,
                         others: List<FileSpan>): FileSpan? {
            val othersByStart = others.sortedBy { it.start }
            var next = 0
            var reach = 0L
            for (span in sorted) {
                while (next < othersByStart.size && othersByStart[next].start < span.end) {
                    reach = maxOf(reach, othersByStart[next].end)
                    next++
                }
                if (reach > span.start) {
                    return span
                }
            }
            return null
        }
    }

    // endregion State

    // region Methods

    fun overlaps(other: FileSpan): Boolean = start < other.end && other.start < end

    fun contains(other: FileSpan): Boolean = start <= other.start && other.end <= end

    // endregion Methods
}
