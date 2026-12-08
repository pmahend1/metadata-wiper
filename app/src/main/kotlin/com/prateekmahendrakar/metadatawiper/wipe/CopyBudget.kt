package com.prateekmahendrakar.metadatawiper.wipe

/*
 * Kept downloads add up, while cleaning one file at a time only ever needs room for one output.
 * A copy is kept only while the free space left still covers the largest file in the selection;
 * past that, a dropped file is downloaded again when it's cleaned.
 */
object CopyBudget {

    // region Methods

    // Copies outside the selection go first, then the largest, so the fewest selected files are downloaded again.
    fun copiesToDrop(copySizes: Map<Long, Long>,
                     selectedIds: Set<Long>,
                     freeSpace: Long,
                     neededSpace: Long): Set<Long> {
        val dropOrder = copySizes.entries.sortedWith(compareBy<Map.Entry<Long, Long>> { it.key in selectedIds }.thenByDescending { it.value })
        var available = freeSpace
        val dropped = mutableSetOf<Long>()
        for (copy in dropOrder) {
            if (available >= neededSpace) {
                break
            }
            dropped += copy.key
            available += copy.value
        }
        return dropped
    }

    // endregion Methods
}
