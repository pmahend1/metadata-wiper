package com.prateekmahendrakar.metadatawiper.storage

import android.os.storage.StorageManager
import java.io.File
import java.io.IOException

// Free space as Android counts it for an app, including cached files the system will clear on request.
class CacheSpace(private val storageManager: StorageManager,
                 private val cacheDir: File) {

    // region Methods

    fun allocatable(): Long {
        return try {
            storageManager.getAllocatableBytes(storageManager.getUuidForPath(cacheDir))
        } catch (_: IOException) {
            cacheDir.usableSpace
        }
    }

    // Space counted by allocatable() may still be held by other apps' caches until this clears it.
    fun reserve(bytes: Long): Boolean {
        return try {
            storageManager.allocateBytes(storageManager.getUuidForPath(cacheDir), bytes)
            true
        } catch (_: IOException) {
            cacheDir.usableSpace >= bytes
        }
    }

    // endregion Methods
}
