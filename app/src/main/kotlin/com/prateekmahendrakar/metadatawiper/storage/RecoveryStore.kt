package com.prateekmahendrakar.metadatawiper.storage

import java.io.File
import java.util.UUID

/*
 * Verified cleaned copies waiting to replace an original. In filesDir, not the cache: Android can
 * clear the cache while the app isn't running, which is exactly when a copy has to survive. Not
 * under filesDir/files either, because MWDocumentsProvider exports that directory.
 */
class RecoveryStore(filesDir: File) {

    // region State

    private val directory = File(filesDir, "recovery")

    // endregion State

    // region Methods

    // The cache and filesDir share the app's data partition, so this is normally a rename.
    fun keep(cleaned: File): File {
        directory.mkdirs()
        val kept = File(directory, "${UUID.randomUUID()}.kept")
        if (cleaned.renameTo(kept)) {
            return kept
        }
        try {
            cleaned.copyTo(kept)
        } catch (e: Exception) {
            kept.delete()
            throw e
        }
        cleaned.delete()
        return kept
    }

    // A copy that no journal entry names was kept just before a kill, while the original was still untouched.
    fun deleteAllExcept(paths: Set<String>) {
        directory.listFiles()
            ?.filter { (it.absolutePath in paths) == false }
            ?.forEach { it.deleteRecursively() }
    }

    // endregion Methods
}
