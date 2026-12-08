package com.prateekmahendrakar.metadatawiper.wipe

import android.net.Uri
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import com.prateekmahendrakar.metadatawiper.DocumentFilesProvider
import com.prateekmahendrakar.metadatawiper.MediaFixtures
import com.prateekmahendrakar.metadatawiper.metadata.FileFormat
import com.prateekmahendrakar.metadatawiper.metadata.FormatHandlerRegistry
import com.prateekmahendrakar.metadatawiper.metadata.StripOptions
import com.prateekmahendrakar.metadatawiper.metadata.movie.IsoMediaHandler
import com.prateekmahendrakar.metadatawiper.storage.DocumentStore
import com.prateekmahendrakar.metadatawiper.storage.PendingWrite
import com.prateekmahendrakar.metadatawiper.storage.PendingWriteKind
import com.prateekmahendrakar.metadatawiper.storage.RecoveryStore
import com.prateekmahendrakar.metadatawiper.storage.TempFileStore
import com.prateekmahendrakar.metadatawiper.storage.WipeJournal
import com.prateekmahendrakar.metadatawiper.verify.DecodeVerifier
import com.prateekmahendrakar.metadatawiper.verify.MediaDecodeVerifier
import com.prateekmahendrakar.metadatawiper.verify.PdfVerifier
import org.junit.After
import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertThrows
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import java.io.File

/*
 * A process kill is simulated by throwing an Error from the progress callback: WipeFilesUseCase's
 * catch blocks only handle Exceptions, so nothing gets to tidy up, as after a real kill.
 */
@RunWith(AndroidJUnit4::class)
class RecoverWritesUseCaseTest {

    // region State

    private class SimulatedKill : Error("Process killed")

    private val context = InstrumentationRegistry.getInstrumentation().targetContext
    private val tempDirectory = File(context.cacheDir, "test-recovery-temp")
    private val filesDirectory = File(context.cacheDir, "test-recovery-files")
    private val documentStore = DocumentStore(context.contentResolver)
    private val journal = WipeJournal(filesDirectory)
    private val recoveryStore = RecoveryStore(filesDirectory)
    private val pendingWrites = PendingWrites(documentStore, journal, recoveryStore)
    private val keptCopies
        get() = File(filesDirectory, "recovery").listFiles().orEmpty()
    private val fixtures = mutableListOf<File>()

    // endregion State

    // region Methods

    @Before
    fun setUp() {
        tempDirectory.mkdirs()
        filesDirectory.mkdirs()
    }

    @After
    fun tearDown() {
        tempDirectory.deleteRecursively()
        filesDirectory.deleteRecursively()
        fixtures.forEach { it.delete() }
    }

    @Test
    fun anOverwriteLeavesNoEntryOrCopyBehind() {
        val original = fixture()
        val wipeFiles = wipeFiles()
        val result = wipeFiles.wipe(wipeFiles.inspect(Uri.fromFile(original), id = 0).file, OverwriteDestination, StripOptions(), WipeMonitor())

        assertTrue("$result", result is CleanedResult)
        assertTrue(journal.entries().isEmpty())
        assertTrue(keptCopies.isEmpty())
    }

    @Test
    fun anOverwriteKilledMidWriteIsFinishedOnTheNextLaunch() {
        val original = fixture()
        val wipeFiles = wipeFiles()
        val file = wipeFiles.inspect(Uri.fromFile(original), id = 0).file

        assertThrows(SimulatedKill::class.java) { wipeFiles.wipe(file, OverwriteDestination, StripOptions(), killedIn(WipePhase.Writing)) }
        // The fixture is written in one call, so cut it off by hand: a kill can land anywhere in the copy.
        original.writeBytes(original.readBytes().copyOf(100))
        val cleaned = File(checkNotNull(journal.entries().single().keptCopy)).readBytes()
        val notices = recoverWrites().recover { _, _ -> }

        assertEquals(listOf(RecoveryNotice(RecoveryNoticeKind.Finished, file.displayName)), notices)
        assertArrayEquals(cleaned, original.readBytes())
        assertEquals(false, wipeFiles.inspect(Uri.fromFile(original), id = 0).file.hasRemovableMetadata(StripOptions()))
        assertTrue(journal.entries().isEmpty())
        assertTrue(keptCopies.isEmpty())
    }

    @Test
    fun anOverwriteThatFailsMidWriteKeepsItsCopyToSave() {
        val original = fixture()
        val wipeFiles = wipeFiles()
        val failing = WipeMonitor(onProgress = { phase, _ -> if (phase == WipePhase.Writing) throw IllegalStateException("Disk error") })
        val result = wipeFiles.wipe(wipeFiles.inspect(Uri.fromFile(original), id = 0).file, OverwriteDestination, StripOptions(), failing)

        assertEquals(FailedResult(WipeFailure.WriteFailed), result)
        val entry = recoverWrites().unfinishedReplacements().single()
        assertTrue(File(checkNotNull(entry.keptCopy)).exists())
    }

    @Test
    fun anOverwriteThatCannotOpenTheOriginalKeepsNothing() {
        val original = fixture()
        val before = original.readBytes()
        val wipeFiles = wipeFiles()
        val file = wipeFiles.inspect(Uri.fromFile(original), id = 0).file
        original.setWritable(false)
        val result = wipeFiles.wipe(file, OverwriteDestination, StripOptions(), WipeMonitor())

        assertEquals(FailedResult(WipeFailure.WriteFailed), result)
        assertArrayEquals(before, original.readBytes())
        assertTrue(journal.entries().isEmpty())
        assertTrue(keptCopies.isEmpty())
    }

    @Test
    fun aReplacementThatCannotBeFinishedKeepsItsCopyUntilSaved() {
        val bytes = ByteArray(1000) { it.toByte() }
        val kept = keptCopyOf(bytes)
        val unreachable = Uri.fromFile(File(filesDirectory, "missing/clip.mp4"))
        journal.write(replaceEntry(unreachable, kept))
        val recoverWrites = recoverWrites()

        assertTrue(recoverWrites.recover { _, _ -> }.isEmpty())
        val entry = recoverWrites.unfinishedReplacements().single()
        assertTrue(kept.exists())

        val saved = DocumentFilesProvider.uriFor("saved-${System.nanoTime()}.mp4")
        assertTrue(recoverWrites.saveKeptCopy(entry, saved) { })
        assertArrayEquals(bytes, read(saved))
        assertTrue(journal.entries().isEmpty())
        assertFalse(kept.exists())
        documentStore.delete(saved)
    }

    @Test
    fun aReplacementWithoutItsCopyIsReportedLost() {
        val gone = File(filesDirectory, "recovery/gone.kept")
        journal.write(PendingWrite(id = "lost",
                                   kind = PendingWriteKind.Replacement,
                                   targetUri = Uri.fromFile(fixture()).toString(),
                                   displayName = "clip.mp4",
                                   expectedLength = 100,
                                   keptCopy = gone.absolutePath))

        assertEquals(listOf(RecoveryNotice(RecoveryNoticeKind.Lost, "clip.mp4")), recoverWrites().recover { _, _ -> })
        assertTrue(journal.entries().isEmpty())
    }

    @Test
    fun savingKilledBeforeWritingLeavesNoDocument() {
        val document = createdDocument()

        assertThrows(SimulatedKill::class.java) { wipeTo(document, killedIn(WipePhase.Stripping)) }
        recoverWrites().recover { _, _ -> }

        assertFalse(exists(document))
        assertTrue(journal.entries().isEmpty())
    }

    @Test
    fun savingCutOffMidWriteLeavesNoDocument() {
        val document = createdDocument()

        assertThrows(SimulatedKill::class.java) { wipeTo(document, killedIn(WipePhase.Writing)) }
        checkNotNull(context.contentResolver.openOutputStream(document, "wt")).use { it.write(ByteArray(100)) }
        recoverWrites().recover { _, _ -> }

        assertFalse(exists(document))
    }

    @Test
    fun savingKilledAfterTheLastByteKeepsTheDocument() {
        val document = createdDocument()

        assertThrows(SimulatedKill::class.java) { wipeTo(document, killedIn(WipePhase.Writing, atFraction = 1f)) }
        recoverWrites().recover { _, _ -> }

        assertTrue(exists(document))
        assertTrue(journal.entries().isEmpty())
        documentStore.delete(document)
    }

    @Test
    fun aCopyNoEntryNamesIsDeletedOnLaunch() {
        val orphan = keptCopyOf(ByteArray(10))
        recoverWrites().recover { _, _ -> }

        assertFalse(orphan.exists())
    }

    private fun killedIn(phase: WipePhase,
                         atFraction: Float = 0f): WipeMonitor {
        return WipeMonitor(onProgress = { current, fraction ->
            if (current == phase && fraction != null && fraction >= atFraction) {
                throw SimulatedKill()
            }
        })
    }

    private fun wipeTo(document: Uri,
                       monitor: WipeMonitor) {
        val wipeFiles = wipeFiles()
        wipeFiles.wipe(wipeFiles.inspect(Uri.fromFile(fixture()), id = 0).file, DocumentDestination(document), StripOptions(), monitor)
    }

    // The picker creates the document before the app writes anything to it.
    private fun createdDocument(): Uri {
        val document = DocumentFilesProvider.uriFor("created-${System.nanoTime()}.mp4")
        checkNotNull(context.contentResolver.openOutputStream(document, "wt")).close()
        return document
    }

    private fun exists(document: Uri): Boolean {
        return checkNotNull(context.contentResolver.query(document, null, null, null, null)).use { it.count > 0 }
    }

    private fun read(document: Uri): ByteArray {
        return checkNotNull(context.contentResolver.openInputStream(document)).use { it.readBytes() }
    }

    private fun keptCopyOf(bytes: ByteArray): File {
        val cleaned = File(tempDirectory, "cleaned-${System.nanoTime()}").apply { writeBytes(bytes) }
        return recoveryStore.keep(cleaned)
    }

    private fun replaceEntry(target: Uri,
                             kept: File): PendingWrite {
        return PendingWrite(id = "replacement",
                            kind = PendingWriteKind.Replacement,
                            targetUri = target.toString(),
                            displayName = "clip.mp4",
                            expectedLength = kept.length(),
                            keptCopy = kept.absolutePath,
                            mimeType = "video/mp4")
    }

    private fun fixture(): File = MediaFixtures.copyToCache("mp4-android.mp4").also { fixtures += it }

    private fun wipeFiles(): WipeFilesUseCase {
        return WipeFilesUseCase(documentStore,
                                TempFileStore(tempDirectory, measureFreeSpace = { Long.MAX_VALUE }),
                                pendingWrites,
                                DecodeVerifier(),
                                MediaDecodeVerifier(),
                                PdfVerifier(),
                                FormatHandlerRegistry(listOf(IsoMediaHandler(FileFormat.Mp4))))
    }

    private fun recoverWrites(): RecoverWritesUseCase = RecoverWritesUseCase(documentStore, pendingWrites)

    // endregion Methods
}
