package com.prateekmahendrakar.metadatawiper

import android.os.storage.StorageManager
import org.robolectric.annotation.Implementation
import org.robolectric.annotation.Implements
import org.robolectric.shadows.ShadowStorageManager
import java.io.File
import java.io.IOException
import java.util.UUID

// Robolectric's StorageManager can't map a path to a volume, so this answers for the app's one volume.
@Implements(StorageManager::class)
class ShadowStorageSpace : ShadowStorageManager() {

    // region State

    companion object {
        var allocatableBytes = 0L
        var isUnavailable = false
        val allocated = mutableListOf<Long>()

        fun reset() {
            allocatableBytes = 0L
            isUnavailable = false
            allocated.clear()
        }
    }

    // endregion State

    // region Methods

    @Implementation
    fun getUuidForPath(path: File): UUID {
        if (isUnavailable) {
            throw IOException("No volume for $path")
        }
        return StorageManager.UUID_DEFAULT
    }

    @Implementation
    fun getAllocatableBytes(storageUuid: UUID): Long = allocatableBytes

    @Implementation
    fun allocateBytes(storageUuid: UUID,
                      bytes: Long) {
        if (bytes > allocatableBytes) {
            throw IOException("Not enough space")
        }
        allocated += bytes
    }

    // endregion Methods
}
