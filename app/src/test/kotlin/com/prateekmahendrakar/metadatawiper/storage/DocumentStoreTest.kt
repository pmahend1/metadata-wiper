package com.prateekmahendrakar.metadatawiper.storage

import android.app.Application
import android.content.ContentResolver
import android.net.Uri
import com.prateekmahendrakar.metadatawiper.FakeDocumentsProvider
import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertThrows
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment
import java.io.File
import java.io.FileNotFoundException

@RunWith(RobolectricTestRunner::class)
class DocumentStoreTest {

    // region State

    @get:Rule
    val folder = TemporaryFolder()

    private val application: Application = RuntimeEnvironment.getApplication()
    private val store = DocumentStore(application.contentResolver)
    private lateinit var provider: FakeDocumentsProvider

    private val photo = FakeDocumentsProvider.uriFor("photo.jpg")
    private val missing = FakeDocumentsProvider.uriFor("missing.jpg")
    private val unknownProvider = Uri.parse("content://com.example.none/document/1")

    // endregion State

    // region Methods

    @Before
    fun setUp() {
        provider = FakeDocumentsProvider.install(folder.root)
        File(folder.root, "photo.jpg").apply {
            writeBytes(ByteArray(10) { it.toByte() })
            setLastModified(1_700_000_000_000)
        }
    }

    @Test
    fun aDocumentReportsItsNameSizeAndVersion() {
        assertEquals("photo.jpg", store.displayName(photo))
        assertEquals(10L, store.size(photo))
        assertEquals(DocumentVersion(size = 10, lastModified = 1_700_000_000_000), store.version(photo))
    }

    @Test
    fun aMissingDocumentReportsNothing() {
        assertNull(store.displayName(missing))
        assertNull(store.size(missing))
        assertEquals(DocumentVersion(size = null, lastModified = null), store.version(missing))
    }

    @Test
    fun aProviderThatIsNotInstalledReportsNothing() {
        assertNull(store.displayName(unknownProvider))
        assertNull(store.size(unknownProvider))
        assertEquals(DocumentVersion(size = null, lastModified = null), store.version(unknownProvider))
    }

    @Test
    fun columnsAProviderLeavesOutReadAsUnknown() {
        provider.omitsColumns = true

        assertNull(store.displayName(photo))
        assertNull(store.size(photo))
        assertEquals(DocumentVersion(size = null, lastModified = null), store.version(photo))
    }

    @Test
    fun nullColumnsReadAsUnknown() {
        provider.reportsSize = false
        provider.reportsLastModified = false

        assertNull(store.size(photo))
        assertEquals(DocumentVersion(size = null, lastModified = null), store.version(photo))
        assertFalse(store.version(photo).isKnown)
    }

    @Test
    fun aDocumentReadsBackItsBytes() {
        val copy = folder.newFile("copy.bin")
        store.copyTo(photo, copy)

        assertArrayEquals(File(folder.root, "photo.jpg").readBytes(), copy.readBytes())
        assertEquals(10L, store.openFileDescriptor(photo).use { it.statSize })
        assertEquals(10, store.openInputStream(photo).use { it.readBytes().size })
    }

    @Test
    fun aProviderWithoutADescriptorFailsEveryOpen() {
        provider.returnsNoDescriptor = true

        assertThrows(FileNotFoundException::class.java) { store.openFileDescriptor(photo) }
        assertThrows(FileNotFoundException::class.java) { store.openInputStream(photo) }
        assertThrows(FileNotFoundException::class.java) { store.writeDocument(photo, folder.newFile()) }
    }

    @Test
    fun writingADocumentTruncatesWhatWasThere() {
        val shorter = folder.newFile("short.bin").apply { writeBytes(byteArrayOf(7, 7, 7)) }
        var wrapped = false
        store.writeDocument(photo, shorter) { output ->
            wrapped = true
            output
        }

        assertTrue(wrapped)
        assertArrayEquals(byteArrayOf(7, 7, 7), File(folder.root, "photo.jpg").readBytes())
    }

    @Test
    fun aDocumentCreatedInAFolderCanBeFilledAndDeleted() {
        val created = store.createInFolder(FakeDocumentsProvider.folderTreeUri(), "image/jpeg", "clean.jpg")
        store.writeDocument(created, File(folder.root, "photo.jpg"))

        assertEquals("clean.jpg", store.displayName(created))
        assertEquals(10L, store.size(created))

        store.delete(created)

        assertNull(store.displayName(created))
        assertEquals(listOf("clean.jpg"), provider.deleted)
    }

    @Test
    fun aFolderThatCreatesNothingThrows() {
        provider.failsCreating = true

        assertThrows(FileNotFoundException::class.java) { store.createInFolder(FakeDocumentsProvider.folderTreeUri(), "image/jpeg", "clean.jpg") }
    }

    @Test
    fun aRefusedDeleteIsIgnored() {
        provider.failsDeleting = true

        store.delete(photo)

        assertTrue(File(folder.root, "photo.jpg").exists())
    }

    @Test
    fun aPermissionIsHeldOnceAndReleased() {
        assertTrue(store.holdPermission(photo))
        assertFalse(store.holdPermission(photo))
        assertEquals(listOf(photo), application.contentResolver.persistedUriPermissions.map { it.uri })

        store.releasePermission(photo)

        assertTrue(application.contentResolver.persistedUriPermissions.isEmpty())
    }

    @Test
    fun aPermissionThePickerDidNotOfferIsNotHeld() {
        val refusing = DocumentStore(RefusingContentResolver(application))

        assertFalse(refusing.holdPermission(photo))
        refusing.releasePermission(photo)
    }

    // endregion Methods

    // Refuses persistable grants, as the system does for a URI the picker granted without FLAG_GRANT_PERSISTABLE_URI_PERMISSION.
    private class RefusingContentResolver(application: Application) : ContentResolver(application) {

        // region Methods

        override fun takePersistableUriPermission(uri: Uri,
                                                  modeFlags: Int) = throw SecurityException("No persistable grant")

        override fun releasePersistableUriPermission(uri: Uri,
                                                     modeFlags: Int) = throw SecurityException("No persistable grant")

        // endregion Methods
    }
}
