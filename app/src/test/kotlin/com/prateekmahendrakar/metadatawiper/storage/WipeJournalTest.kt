package com.prateekmahendrakar.metadatawiper.storage

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import java.io.File

class WipeJournalTest {

    // region State

    @get:Rule
    val folder = TemporaryFolder()

    private val journal by lazy { WipeJournal(folder.root) }
    private val directory by lazy { File(folder.root, "journal") }

    private val replacement = PendingWrite(id = "a",
                                       kind = PendingWriteKind.Replacement,
                                       targetUri = "content://provider/document/42",
                                       displayName = "Café = 1 # draft.mp4",
                                       expectedLength = 1234,
                                       keptCopy = "/data/recovery/a.kept",
                                       mimeType = "video/mp4",
                                       grantUri = "content://provider/document/42")

    // endregion State

    // region Methods

    @Test
    fun anEntryReadsBackAsWritten() {
        journal.write(replacement)

        assertEquals(listOf(replacement), journal.entries())
    }

    @Test
    fun optionalFieldsReadBackAsNull() {
        val created = PendingWrite(id = "b", kind = PendingWriteKind.CreatedDocument, targetUri = "content://x/1", displayName = "")
        journal.write(created)

        assertEquals(listOf(created), journal.entries())
    }

    @Test
    fun writingAnEntryAgainReplacesIt() {
        journal.write(replacement.copy(expectedLength = -1))
        journal.write(replacement)

        assertEquals(listOf(replacement), journal.entries())
    }

    @Test
    fun aRemovedEntryIsGone() {
        journal.write(replacement)
        journal.remove(replacement.id)

        assertTrue(journal.entries().isEmpty())
    }

    @Test
    fun aMissingJournalIsEmpty() {
        assertTrue(journal.entries().isEmpty())
    }

    @Test
    fun aCorruptEntryIsDropped() {
        directory.mkdirs()
        val corrupt = File(directory, "c.entry").apply { writeText("kind=Sideways\n") }
        journal.write(replacement)

        assertEquals(listOf(replacement), journal.entries())
        assertFalse(corrupt.exists())
    }

    @Test
    fun aWriteKilledBeforeItsRenameLeavesTheOldEntryWhole() {
        journal.write(replacement)
        val partial = File(directory, "${replacement.id}.partial").apply { writeText("kind=Repl") }

        assertEquals(listOf(replacement), journal.entries())
        assertFalse(partial.exists())
    }

    @Test
    fun anEntryThatCannotBeReadIsDropped() {
        directory.mkdirs()
        val badEscape = File(directory, "d.entry").apply { writeText("kind=\\uZZZZ\n") }
        val notAFile = File(directory, "e.entry").apply { mkdirs() }

        assertTrue(journal.entries().isEmpty())
        assertFalse(badEscape.exists())
        assertFalse(notAFile.exists())
    }

    // endregion Methods
}
