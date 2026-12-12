package com.prateekmahendrakar.metadatawiper.wipe

import android.app.Application
import android.net.Uri
import com.prateekmahendrakar.metadatawiper.FakeDocumentsProvider
import com.prateekmahendrakar.metadatawiper.storage.DocumentStore
import com.prateekmahendrakar.metadatawiper.storage.PendingWrite
import com.prateekmahendrakar.metadatawiper.storage.PendingWriteKind
import com.prateekmahendrakar.metadatawiper.storage.RecoveryStore
import com.prateekmahendrakar.metadatawiper.storage.WipeJournal
import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment
import java.io.File

@RunWith(RobolectricTestRunner::class)
class RecoverWritesUseCaseTest {

    // region State

    @get:Rule
    val folder = TemporaryFolder()

    private val application: Application = RuntimeEnvironment.getApplication()
    private val documentStore = DocumentStore(application.contentResolver)

    private lateinit var provider: FakeDocumentsProvider
    private lateinit var documents: File
    private lateinit var filesDir: File
    private lateinit var pendingWrites: PendingWrites
    private lateinit var recoverWrites: RecoverWritesUseCase

    private val cleanedBytes = ByteArray(4096) { (it % 251).toByte() }
    private val progress = mutableListOf<Float?>()

    private val keptCopies
        get() = File(filesDir, "recovery").listFiles().orEmpty()

    // endregion State

    // region Methods

    @Before
    fun setUp() {
        documents = folder.newFolder("documents")
        filesDir = folder.newFolder("files")
        provider = FakeDocumentsProvider.install(documents)
        pendingWrites = PendingWrites(documentStore, WipeJournal(filesDir), RecoveryStore(filesDir))
        recoverWrites = RecoverWritesUseCase(documentStore, pendingWrites)
    }

    @Test
    fun anInterruptedReplacementIsFinishedFromItsKeptCopy() {
        val target = document("photo.jpg", ByteArray(10))
        interruptedReplacement(target)

        val notices = recover()

        assertEquals(listOf(RecoveryNotice(RecoveryNoticeKind.Finished, "photo.jpg")), notices)
        assertArrayEquals(cleanedBytes, File(documents, "photo.jpg").readBytes())
        assertNull(progress.first())
        assertEquals(1f, progress.last())
        assertTrue(pendingWrites.entries().isEmpty())
        assertTrue(keptCopies.isEmpty())
    }

    @Test
    fun aReplacementWhoseKeptCopyIsGoneIsReportedLost() {
        val target = document("photo.jpg", ByteArray(10))
        File(checkNotNull(interruptedReplacement(target).keptCopy)).delete()

        assertEquals(listOf(RecoveryNotice(RecoveryNoticeKind.Lost, "photo.jpg")), recover())
        assertTrue(pendingWrites.entries().isEmpty())
    }

    @Test
    fun aReplacementThatStillCannotBeWrittenKeepsItsCopyForTheUser() {
        val target = document("photo.jpg", ByteArray(10))
        val entry = interruptedReplacement(target)
        provider.failsWrites = true

        assertTrue(recover().isEmpty())
        assertEquals(listOf(entry), recoverWrites.unfinishedReplacements())
        assertTrue(File(checkNotNull(entry.keptCopy)).isFile)
    }

    @Test
    fun aCreatedDocumentThatWasFullyWrittenIsKept() {
        val target = document("saved.jpg", cleanedBytes)
        pendingWrites.startCreatedDocument(target, "photo.jpg", cleanedBytes.size.toLong())

        assertTrue(recover().isEmpty())
        assertTrue(File(documents, "saved.jpg").exists())
        assertTrue(provider.deleted.isEmpty())
        assertTrue(pendingWrites.entries().isEmpty())
    }

    @Test
    fun aCreatedDocumentThatWasNotFullyWrittenIsDeleted() {
        val partial = document("partial.jpg", ByteArray(10))
        val empty = document("empty.jpg", ByteArray(0))
        pendingWrites.startCreatedDocument(partial, "photo.jpg", cleanedBytes.size.toLong())
        pendingWrites.startCreatedDocument(empty, "video.mp4")

        assertTrue(recover().isEmpty())
        assertEquals(setOf("partial.jpg", "empty.jpg"), provider.deleted.toSet())
        assertTrue(pendingWrites.entries().isEmpty())
    }

    @Test
    fun aCreatedDocumentWhoseSizeCannotBeReadIsDeleted() {
        val target = document("saved.jpg", cleanedBytes)
        pendingWrites.startCreatedDocument(target, "photo.jpg", cleanedBytes.size.toLong())
        provider.failsQuerying = true

        recover()

        assertEquals(listOf("saved.jpg"), provider.deleted)
    }

    @Test
    fun aCopyNoEntryNamesIsDeleted() {
        val unnamed = File(filesDir, "recovery/unnamed.kept").apply {
            parentFile?.mkdirs()
            writeBytes(cleanedBytes)
        }

        assertTrue(recover().isEmpty())
        assertFalse(unnamed.exists())
    }

    @Test
    fun aKeptCopyCanBeSavedSomewhereElse() {
        val entry = interruptedReplacement(document("photo.jpg", ByteArray(10)))
        val saveAs = document("photo (cleaned).jpg", ByteArray(0))
        val fractions = mutableListOf<Float>()

        assertTrue(recoverWrites.saveKeptCopy(entry, saveAs) { fractions += it })

        assertArrayEquals(cleanedBytes, File(documents, "photo (cleaned).jpg").readBytes())
        assertEquals(1f, fractions.last())
        assertTrue(pendingWrites.entries().isEmpty())
        assertTrue(keptCopies.isEmpty())
    }

    @Test
    fun aFailedSaveDeletesTheDocumentAndKeepsTheCopy() {
        val entry = interruptedReplacement(document("photo.jpg", ByteArray(10)))
        val saveAs = document("photo (cleaned).jpg", ByteArray(0))
        provider.failsWrites = true

        assertFalse(recoverWrites.saveKeptCopy(entry, saveAs) { })

        assertEquals(listOf("photo (cleaned).jpg"), provider.deleted)
        assertEquals(listOf(entry), recoverWrites.unfinishedReplacements())
        assertTrue(File(checkNotNull(entry.keptCopy)).isFile)
    }

    @Test
    fun anEntryWithoutAKeptCopyCannotBeSaved() {
        val entry = PendingWrite(id = "x", kind = PendingWriteKind.CreatedDocument, targetUri = "content://x/1", displayName = "photo.jpg")
        val saveAs = document("photo (cleaned).jpg", ByteArray(0))

        assertFalse(recoverWrites.saveKeptCopy(entry, saveAs) { })
        assertEquals(listOf("photo (cleaned).jpg"), provider.deleted)
    }

    @Test
    fun aDiscardedCopyIsDeleted() {
        val entry = interruptedReplacement(document("photo.jpg", ByteArray(10)))

        recoverWrites.discard(entry)

        assertTrue(recoverWrites.unfinishedReplacements().isEmpty())
        assertTrue(keptCopies.isEmpty())
        assertEquals(10L, File(documents, "photo.jpg").length())
    }

    private fun recover(): List<RecoveryNotice> = recoverWrites.recover { _, fraction -> progress += fraction }

    private fun document(name: String,
                         bytes: ByteArray): Uri {
        File(documents, name).writeBytes(bytes)
        return FakeDocumentsProvider.uriFor(name)
    }

    // What a kill mid-write leaves: the journal entry and the kept copy, with the original part-written.
    private fun interruptedReplacement(target: Uri): PendingWrite {
        val cleaned = folder.newFile().apply { writeBytes(cleanedBytes) }
        return pendingWrites.startReplacement(target, checkNotNull(documentStore.displayName(target)), "image/jpeg", cleaned)
    }

    // endregion Methods
}
