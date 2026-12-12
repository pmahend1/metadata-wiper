package com.prateekmahendrakar.metadatawiper

import android.Manifest
import android.app.Application
import android.content.pm.ProviderInfo
import android.database.Cursor
import android.os.ParcelFileDescriptor
import android.provider.DocumentsContract
import org.junit.Assert.assertEquals
import org.junit.Assert.assertThrows
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.Robolectric
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment
import java.io.File
import java.io.FileNotFoundException

@RunWith(RobolectricTestRunner::class)
class MWDocumentsProviderTest {

    // region State

    private val application: Application = RuntimeEnvironment.getApplication()
    private val baseDir = File(application.filesDir, "files")
    private lateinit var provider: MWDocumentsProvider

    // endregion State

    // region Methods

    @Before
    fun setUp() {
        baseDir.deleteRecursively()
        provider = Robolectric.buildContentProvider(MWDocumentsProvider::class.java)
                              .create(providerInfo())
                              .get()
        File(baseDir, "notes.txt").writeText("notes")
        File(baseDir, "photo.jpg").writeBytes(ByteArray(3))
        File(baseDir, "album/cover.png").apply {
            parentFile?.mkdirs()
            writeBytes(ByteArray(2))
        }
        File(baseDir, "data.bin").writeBytes(ByteArray(1))
    }

    @Test
    fun theRootIsTheFilesDirectory() {
        provider.queryRoots(null).use { cursor ->
            cursor.moveToFirst()

            assertEquals("root", cursor.string(DocumentsContract.Root.COLUMN_ROOT_ID))
            assertEquals("Files", cursor.string(DocumentsContract.Root.COLUMN_TITLE))
        }
        provider.queryRoots(arrayOf(DocumentsContract.Root.COLUMN_ROOT_ID)).use { assertEquals(1, it.columnCount) }
    }

    @Test
    fun theRootListsItsFilesWithTheirTypes() {
        val types = provider.queryChildDocuments("root", null, null as String?).use { cursor ->
            generateSequence { if (cursor.moveToNext()) cursor.string(DocumentsContract.Document.COLUMN_DISPLAY_NAME) to cursor.string(DocumentsContract.Document.COLUMN_MIME_TYPE) else null }.toMap()
        }

        assertEquals(mapOf("notes.txt" to "text/plain",
                           "photo.jpg" to "image/jpeg",
                           "album" to DocumentsContract.Document.MIME_TYPE_DIR,
                           "data.bin" to "application/octet-stream"),
                     types)
    }

    @Test
    fun aDocumentReportsItsIdAndSize() {
        provider.queryDocument("root:album/cover.png", null).use { cursor ->
            cursor.moveToFirst()

            assertEquals("root:album/cover.png".replace('/', File.separatorChar), cursor.string(DocumentsContract.Document.COLUMN_DOCUMENT_ID))
            assertEquals("image/png", cursor.string(DocumentsContract.Document.COLUMN_MIME_TYPE))
            assertEquals(2L, cursor.getLong(cursor.getColumnIndexOrThrow(DocumentsContract.Document.COLUMN_SIZE)))
        }
        provider.queryDocument("root", null).use { cursor ->
            cursor.moveToFirst()

            assertEquals("root", cursor.string(DocumentsContract.Document.COLUMN_DOCUMENT_ID))
        }
    }

    // A second start finds the folder there already; an empty path is the root, and a file has no children.
    @Test
    fun answersQueriesForSomeColumnsOnly() {
        val restarted = Robolectric.buildContentProvider(MWDocumentsProvider::class.java).create(providerInfo()).get()
        val idOnly = arrayOf(DocumentsContract.Document.COLUMN_DOCUMENT_ID)

        restarted.queryDocument("root:", idOnly).use { cursor ->
            assertEquals(1, cursor.count)
            assertEquals(1, cursor.columnCount)
        }
        restarted.queryChildDocuments("root:notes.txt", idOnly, null as String?).use { assertEquals(0, it.count) }
    }

    @Test
    fun aJpegExtensionIsReadInAnyCase() {
        File(baseDir, "scan.JPEG").writeBytes(ByteArray(1))
        provider.queryDocument("root:scan.JPEG", null).use { cursor ->
            cursor.moveToFirst()

            assertEquals("image/jpeg", cursor.string(DocumentsContract.Document.COLUMN_MIME_TYPE))
        }
    }

    @Test
    fun documentsOutsideTheRootAreRefused() {
        assertThrows(FileNotFoundException::class.java) { provider.queryDocument("notes.txt", null) }
        assertThrows(FileNotFoundException::class.java) { provider.queryDocument("root:../shared_prefs/settings.xml", null) }
        assertThrows(FileNotFoundException::class.java) { provider.queryDocument("root:missing.txt", null) }
    }

    @Test
    fun aDocumentOpensForReadingAndWriting() {
        provider.openDocument("root:notes.txt", "r", null).use { descriptor ->
            assertEquals("notes", ParcelFileDescriptor.AutoCloseInputStream(descriptor).bufferedReader().readText())
        }
        provider.openDocument("root:notes.txt", "rwt", null).use { descriptor ->
            ParcelFileDescriptor.AutoCloseOutputStream(descriptor).use { it.write("edited".toByteArray()) }
        }

        assertEquals("edited", File(baseDir, "notes.txt").readText())
    }

    @Test
    fun aFolderCannotBeOpenedForWriting() {
        assertThrows(FileNotFoundException::class.java) { provider.openDocument("root:album", "w", null) }
    }

    // As the manifest declares it; DocumentsProvider refuses to start otherwise.
    private fun providerInfo(): ProviderInfo {
        return ProviderInfo().apply {
            authority = "com.prateekmahendrakar.metadatawiper.documents"
            exported = true
            grantUriPermissions = true
            readPermission = Manifest.permission.MANAGE_DOCUMENTS
            writePermission = Manifest.permission.MANAGE_DOCUMENTS
        }
    }

    private fun Cursor.string(column: String): String = getString(getColumnIndexOrThrow(column))

    // endregion Methods
}
