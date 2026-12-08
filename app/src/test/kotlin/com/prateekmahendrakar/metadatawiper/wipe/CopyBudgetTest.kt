package com.prateekmahendrakar.metadatawiper.wipe

import org.junit.Assert.assertEquals
import org.junit.Test

class CopyBudgetTest {

    // region Methods

    @Test
    fun keepsEveryCopyWhileTheLargestFileStillFits() {
        val dropped = CopyBudget.copiesToDrop(mapOf(1L to 300L, 2L to 500L), selectedIds = setOf(1L, 2L), freeSpace = 1_000L, neededSpace = 1_000L)

        assertEquals(emptySet<Long>(), dropped)
    }

    @Test
    fun dropsTheLargestCopyFirst() {
        val dropped = CopyBudget.copiesToDrop(mapOf(1L to 300L, 2L to 500L, 3L to 100L), selectedIds = setOf(1L, 2L, 3L), freeSpace = 600L, neededSpace = 1_000L)

        assertEquals(setOf(2L), dropped)
    }

    @Test
    fun dropsAsManyAsItTakes() {
        val dropped = CopyBudget.copiesToDrop(mapOf(1L to 300L, 2L to 500L, 3L to 100L), selectedIds = setOf(1L, 2L, 3L), freeSpace = 300L, neededSpace = 1_000L)

        assertEquals(setOf(1L, 2L), dropped)
    }

    @Test
    fun dropsEveryCopyWhenEvenThatIsNotEnough() {
        val dropped = CopyBudget.copiesToDrop(mapOf(1L to 300L, 2L to 500L), selectedIds = setOf(1L, 2L), freeSpace = 0L, neededSpace = 1_000L)

        assertEquals(setOf(1L, 2L), dropped)
    }

    @Test
    fun dropsCopiesOutsideTheSelectionBeforeSelectedOnes() {
        val dropped = CopyBudget.copiesToDrop(mapOf(1L to 300L, 2L to 500L), selectedIds = setOf(2L), freeSpace = 800L, neededSpace = 1_000L)

        assertEquals(setOf(1L), dropped)
    }

    @Test
    fun noCopiesMeansNothingToDrop() {
        assertEquals(emptySet<Long>(), CopyBudget.copiesToDrop(emptyMap(), selectedIds = emptySet(), freeSpace = 0L, neededSpace = 1_000L))
    }

    // endregion Methods
}
