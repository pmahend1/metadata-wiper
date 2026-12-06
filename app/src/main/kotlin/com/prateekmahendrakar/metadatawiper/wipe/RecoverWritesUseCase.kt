package com.prateekmahendrakar.metadatawiper.wipe

import android.net.Uri
import androidx.core.net.toUri
import android.util.Log
import com.prateekmahendrakar.metadatawiper.storage.DocumentStore
import com.prateekmahendrakar.metadatawiper.storage.PendingWrite
import com.prateekmahendrakar.metadatawiper.storage.PendingWriteKind
import java.io.File
import java.io.OutputStream

/*
 * Settles files that a process kill left half-written. An interrupted replacement is finished from its
 * kept copy, and a document the app created but didn't fill is deleted. Blocking, and safe to run
 * again: a kill part-way through leaves the entry for the next launch. Nothing here can be cancelled.
 */
class RecoverWritesUseCase(private val documentStore: DocumentStore,
                           private val pendingWrites: PendingWrites) {

    // region State

    private companion object {
        const val TAG = "RecoverWritesUseCase"
    }

    // endregion State

    // region Methods

    fun recover(onProgress: (PendingWrite, Float?) -> Unit): List<RecoveryNotice> {
        val entries = pendingWrites.entries()
        pendingWrites.deleteUnnamedCopies(entries)
        return entries.mapNotNull { settle(it, onProgress) }
    }

    fun unfinishedReplacements(): List<PendingWrite> = pendingWrites.unfinishedReplacements()

    // Saving gets its own journal entry, so a kill part-way through only leaves a partial document to delete.
    fun saveKeptCopy(entry: PendingWrite,
                     documentUri: Uri,
                     onProgress: (Float) -> Unit): Boolean {
        var created: PendingWrite? = null
        val isSaved = try {
            val keptCopy = File(checkNotNull(entry.keptCopy))
            created = pendingWrites.startCreatedDocument(documentUri, entry.displayName, keptCopy.length())
            documentStore.writeDocument(documentUri, keptCopy) { progressStream(it, keptCopy.length(), onProgress) }
            true
        } catch (e: Exception) {
            Log.w(TAG, "Couldn't save a kept copy: ${e.javaClass.simpleName}")
            documentStore.delete(documentUri)
            false
        }
        created?.let { pendingWrites.finish(it) }
        if (isSaved) {
            pendingWrites.finish(entry)
        }
        return isSaved
    }

    fun discard(entry: PendingWrite) = pendingWrites.finish(entry)

    private fun settle(entry: PendingWrite,
                       onProgress: (PendingWrite, Float?) -> Unit): RecoveryNotice? {
        val target = entry.targetUri.toUri()
        val keptCopy = entry.keptCopy?.let(::File)?.takeIf { it.isFile }
        val targetLength = if (entry.kind == PendingWriteKind.CreatedDocument) sizeOrNull(target) else null
        return when (RecoveryPlan.actionFor(entry, keptCopy?.length(), targetLength)) {
            RecoveryAction.Rewrite -> rewrite(entry, target, checkNotNull(keptCopy), onProgress)
            RecoveryAction.ReportLost -> {
                pendingWrites.finish(entry)
                RecoveryNotice(RecoveryNoticeKind.Lost, entry.displayName)
            }
            RecoveryAction.KeepDocument -> {
                pendingWrites.finish(entry)
                null
            }
            RecoveryAction.DeleteDocument -> {
                documentStore.delete(target)
                pendingWrites.finish(entry)
                null
            }
        }
    }

    // A failure keeps the entry and its copy, which the user is then asked to save somewhere else.
    private fun rewrite(entry: PendingWrite,
                        target: Uri,
                        keptCopy: File,
                        onProgress: (PendingWrite, Float?) -> Unit): RecoveryNotice? {
        onProgress(entry, null)
        return try {
            documentStore.writeDocument(target, keptCopy) { progressStream(it, keptCopy.length()) { fraction -> onProgress(entry, fraction) } }
            pendingWrites.finish(entry)
            RecoveryNotice(RecoveryNoticeKind.Finished, entry.displayName)
        } catch (e: Exception) {
            Log.w(TAG, "Couldn't finish an interrupted replacement: ${e.javaClass.simpleName}")
            null
        }
    }

    private fun sizeOrNull(uri: Uri): Long? {
        return try {
            documentStore.size(uri)
        } catch (_: Exception) {
            null
        }
    }

    private fun progressStream(output: OutputStream,
                               totalBytes: Long,
                               onProgress: (Float) -> Unit): OutputStream = ProgressOutputStream(output, totalBytes, { false }, onProgress)

    // endregion Methods
}
