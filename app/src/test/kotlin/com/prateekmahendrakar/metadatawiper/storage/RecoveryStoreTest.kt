package com.prateekmahendrakar.metadatawiper.storage

import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertThrows
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import java.io.File

class RecoveryStoreTest {

    // region State

    @get:Rule
    val folder = TemporaryFolder()

    private val store by lazy { RecoveryStore(File(folder.root, "files")) }

    // endregion State

    // region Methods

    @Test
    fun keepingMovesTheFileOutOfTheCache() {
        val bytes = byteArrayOf(1, 2, 3)
        val cleaned = folder.newFile("cleaned.tmp").apply { writeBytes(bytes) }
        val kept = store.keep(cleaned)

        assertFalse(cleaned.exists())
        assertArrayEquals(bytes, kept.readBytes())
        assertEquals(File(folder.root, "files/recovery"), kept.parentFile)
    }

    @Test
    fun copiesNotNamedAreDeleted() {
        val named = store.keep(folder.newFile("a.tmp"))
        val unnamed = store.keep(folder.newFile("b.tmp"))
        store.deleteAllExcept(setOf(named.absolutePath))

        assertTrue(named.exists())
        assertFalse(unnamed.exists())
    }

    @Test
    fun aCopyThatCannotBeKeptLeavesNothingBehind() {
        assertThrows(NoSuchFileException::class.java) { store.keep(File(folder.root, "missing.tmp")) }
        assertTrue(File(folder.root, "files/recovery").listFiles().orEmpty().isEmpty())
    }

    // endregion Methods
}
