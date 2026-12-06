package com.prateekmahendrakar.metadatawiper.wipe

import android.net.Uri
import androidx.core.net.toUri
import com.prateekmahendrakar.metadatawiper.storage.DocumentStore
import com.prateekmahendrakar.metadatawiper.storage.PendingWrite
import com.prateekmahendrakar.metadatawiper.storage.PendingWriteKind
import com.prateekmahendrakar.metadatawiper.storage.RecoveryStore
import com.prateekmahendrakar.metadatawiper.storage.WipeJournal
import java.io.File
import java.util.UUID

/*
 * Journals every file being written that a process kill could leave incomplete, so RecoverWritesUseCase can
 * settle it on the next launch. Callers finish an entry only once its output stream has closed.
 */
class PendingWrites(private val documentStore: DocumentStore,
                    private val journal: WipeJournal,
                    private val recoveryStore: RecoveryStore) {

    // region Methods

    fun startCreatedDocument(documentUri: Uri,
                             displayName: String,
                             expectedLength: Long = -1L,
                             grantUri: Uri = documentUri): PendingWrite {
        return record(PendingWrite(id = UUID.randomUUID().toString(),
                                   kind = PendingWriteKind.CreatedDocument,
                                   targetUri = documentUri.toString(),
                                   displayName = displayName,
                                   expectedLength = expectedLength,
                                   grantUri = hold(grantUri)))
    }

    // Moves the verified file out of the cache before the original is touched, so it outlives a kill.
    fun startReplacement(target: Uri,
                     displayName: String,
                     mimeType: String,
                     cleaned: File): PendingWrite {
        val kept = recoveryStore.keep(cleaned)
        return record(PendingWrite(id = UUID.randomUUID().toString(),
                                   kind = PendingWriteKind.Replacement,
                                   targetUri = target.toString(),
                                   displayName = displayName,
                                   expectedLength = kept.length(),
                                   keptCopy = kept.absolutePath,
                                   mimeType = mimeType,
                                   grantUri = hold(target)))
    }

    fun expect(entry: PendingWrite,
               length: Long): PendingWrite = record(entry.copy(expectedLength = length))

    // The entry goes first: a kill after that leaves only an unnamed copy, which the next launch deletes.
    fun finish(entry: PendingWrite) {
        journal.remove(entry.id)
        entry.keptCopy?.let { File(it).delete() }
        entry.grantUri?.let { documentStore.releasePermission(it.toUri()) }
    }

    fun entries(): List<PendingWrite> = journal.entries()

    fun unfinishedReplacements(): List<PendingWrite> = journal.entries().filter { it.kind == PendingWriteKind.Replacement }

    fun deleteUnnamedCopies(entries: List<PendingWrite>) {
        recoveryStore.deleteAllExcept(entries.mapNotNull { it.keptCopy }.toSet())
    }

    private fun record(entry: PendingWrite): PendingWrite {
        try {
            journal.write(entry)
        } catch (e: Exception) {
            finish(entry)
            throw e
        }
        return entry
    }

    private fun hold(uri: Uri): String? = if (documentStore.holdPermission(uri)) uri.toString() else null

    // endregion Methods
}
