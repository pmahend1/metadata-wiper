package com.prateekmahendrakar.metadatawiper.storage

import java.io.File

/*
 * Temporary copies of user files hold the very metadata the app removes, so they live in one
 * private directory. A cleaned copy is deleted when its file is done, and a cloud file's
 * download when the file leaves the screen. Clearing the directory on start catches anything a
 * crash or process kill left behind.
 */
class TempFileStore(cacheDir: File,
                    private val measureFreeSpace: () -> Long,
                    private val reserveSpace: (Long) -> Boolean = { true }) {

    // region State

    private val directory = File(cacheDir, "wipe")

    // endregion State

    // region Methods

    fun freeSpace(): Long = measureFreeSpace()

    fun reserve(bytes: Long): Boolean = reserveSpace(bytes)

    fun clear() {
        directory.listFiles()?.forEach { it.deleteRecursively() }
    }

    inline fun <T> withTempFile(block: (File) -> T): T {
        val file = create()
        try {
            return block(file)
        } finally {
            file.delete()
        }
    }

    fun create(): File {
        directory.mkdirs()
        return File.createTempFile("wipe", ".tmp", directory)
    }

    // endregion Methods
}
