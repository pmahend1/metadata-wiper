package com.prateekmahendrakar.metadatawiper.storage

import android.app.Application
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertTrue
import org.junit.Assume.assumeTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment
import java.io.File

@RunWith(RobolectricTestRunner::class)
class SharedFileStoreTest {

    // region State

    private val application: Application = RuntimeEnvironment.getApplication()
    private val store = SharedFileStore(application)

    // endregion State

    // region Methods

    @Test
    fun twoFilesWithTheSameNameGetTheirOwnSlots() {
        val first = store.fileFor(0, "photo.jpg")
        val second = store.fileFor(1, "photo.jpg")

        assertNotEquals(first, second)
        assertEquals("photo.jpg", second.name)
        assertTrue(first.parentFile!!.isDirectory)
    }

    @Test
    fun clearingDeletesEverySharedCopy() {
        store.fileFor(0, "photo.jpg").writeText("cleaned")
        store.fileFor(1, "video.mp4").writeText("cleaned")

        store.clear()

        assertTrue(File(application.cacheDir, "shared").listFiles().orEmpty().isEmpty())
    }

    // Checks the <cache-path> in shared_file_paths.xml. FileProvider matches roots with "/", so it can't run on Windows.
    @Test
    fun aSharedCopyHasAUriFromTheAppsFileProvider() {
        assumeTrue(File.separatorChar == '/')
        val file = store.fileFor(0, "photo.jpg").apply { writeText("cleaned") }

        val uri = store.uriFor(file)

        assertEquals("${application.packageName}.fileprovider", uri.authority)
        assertEquals("/shared/0/photo.jpg", uri.path)
    }

    // endregion Methods
}
