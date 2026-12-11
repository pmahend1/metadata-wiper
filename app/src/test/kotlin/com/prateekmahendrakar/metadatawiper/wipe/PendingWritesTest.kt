package com.prateekmahendrakar.metadatawiper.wipe

import android.app.Application
import com.prateekmahendrakar.metadatawiper.FakeDocumentsProvider
import com.prateekmahendrakar.metadatawiper.storage.DocumentStore
import com.prateekmahendrakar.metadatawiper.storage.PendingWriteKind
import com.prateekmahendrakar.metadatawiper.storage.RecoveryStore
import com.prateekmahendrakar.metadatawiper.storage.WipeJournal
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertThrows
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment
import java.io.File
import java.io.IOException

@RunWith(RobolectricTestRunner::class)
class PendingWritesTest {

    // region State

    @get:Rule
    val folder = TemporaryFolder()

    private val application: Application = RuntimeEnvironment.getApplication()
    private val documentStore = DocumentStore(application.contentResolver)

    private lateinit var filesDir: File
    private lateinit var pendingWrites: PendingWrites

    private val target = FakeDocumentsProvider.uriFor("photo.jpg")

    private val keptCopies
        get() = File(filesDir, "recovery").listFiles().orEmpty()

    // endregion State

    // region Methods

    @Before
    fun setUp() {
        filesDir = folder.newFolder("files")
        FakeDocumentsProvider.install(folder.newFolder("documents"))
        pendingWrites = PendingWrites(documentStore, WipeJournal(filesDir), RecoveryStore(filesDir))
    }

    @Test
    fun aReplacementKeepsTheCleanedCopyAndHoldsThePermission() {
        val cleaned = folder.newFile().apply { writeBytes(ByteArray(64)) }
        val entry = pendingWrites.startReplacement(target, "photo.jpg", "image/jpeg", cleaned)

        assertEquals(PendingWriteKind.Replacement, entry.kind)
        assertEquals(64L, entry.expectedLength)
        assertFalse(cleaned.exists())
        assertTrue(File(checkNotNull(entry.keptCopy)).isFile)
        assertEquals(target.toString(), entry.grantUri)
        assertEquals(listOf(entry), pendingWrites.unfinishedReplacements())

        pendingWrites.finish(entry)

        assertTrue(pendingWrites.entries().isEmpty())
        assertTrue(keptCopies.isEmpty())
        assertTrue(application.contentResolver.persistedUriPermissions.isEmpty())
    }

    @Test
    fun aPermissionTheAppAlreadyHeldIsNotReleased() {
        documentStore.holdPermission(target)
        val entry = pendingWrites.startCreatedDocument(target, "photo.jpg")

        assertNull(entry.grantUri)

        pendingWrites.finish(entry)

        assertEquals(listOf(target), application.contentResolver.persistedUriPermissions.map { it.uri })
    }

    @Test
    fun theExpectedLengthIsRecordedOnceKnown() {
        val entry = pendingWrites.startCreatedDocument(target, "photo.jpg")

        val updated = pendingWrites.expect(entry, 1234)

        assertEquals(-1L, entry.expectedLength)
        assertEquals(listOf(updated), pendingWrites.entries())
        assertEquals(1234L, updated.expectedLength)
    }

    @Test
    fun aReplacementThatCannotBeJournaledLeavesNothingBehind() {
        File(filesDir, "journal").writeText("a file where the directory should be")
        val cleaned = folder.newFile().apply { writeBytes(ByteArray(64)) }

        assertThrows(IOException::class.java) { pendingWrites.startReplacement(target, "photo.jpg", "image/jpeg", cleaned) }
        assertTrue(keptCopies.isEmpty())
        assertTrue(application.contentResolver.persistedUriPermissions.isEmpty())
    }

    @Test
    fun onlyCopiesAnEntryNamesSurvive() {
        val cleaned = folder.newFile().apply { writeBytes(ByteArray(64)) }
        val entry = pendingWrites.startReplacement(target, "photo.jpg", "image/jpeg", cleaned)
        val unnamed = File(filesDir, "recovery/unnamed.kept").apply { writeText("left by a kill") }

        pendingWrites.deleteUnnamedCopies(pendingWrites.entries())

        assertFalse(unnamed.exists())
        assertTrue(File(checkNotNull(entry.keptCopy)).isFile)
    }

    // endregion Methods
}
