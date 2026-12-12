package com.prateekmahendrakar.metadatawiper

import android.content.ContentProvider
import android.content.ContentValues
import android.database.Cursor
import android.database.MatrixCursor
import android.net.Uri
import android.os.Bundle
import android.os.ParcelFileDescriptor
import android.provider.DocumentsContract
import android.provider.OpenableColumns
import androidx.core.os.BundleCompat
import org.robolectric.Robolectric
import java.io.File
import java.io.FileNotFoundException

/*
 * Stands in for a documents provider over one directory: queries, "wt" writes, and create and
 * delete through DocumentsContract. A real DocumentsProvider must be guarded by MANAGE_DOCUMENTS,
 * so this answers DocumentsContract's calls itself. The switches below make it behave like a
 * cloud provider or fail the way real ones do.
 */
class FakeDocumentsProvider : ContentProvider() {

    // region State

    companion object {
        const val AUTHORITY = "com.prateekmahendrakar.metadatawiper.test.documents"
        const val FOLDER_ID = "folder"

        // DocumentsContract's hidden method names and extra.
        private const val METHOD_CREATE_DOCUMENT = "android:createDocument"
        private const val METHOD_DELETE_DOCUMENT = "android:deleteDocument"
        private const val EXTRA_URI = "uri"

        fun install(directory: File): FakeDocumentsProvider {
            val provider = Robolectric.buildContentProvider(FakeDocumentsProvider::class.java)
                                      .create(AUTHORITY)
                                      .get()
            provider.directory = directory
            return provider
        }

        fun uriFor(name: String): Uri = DocumentsContract.buildDocumentUri(AUTHORITY, name)

        fun folderTreeUri(): Uri = DocumentsContract.buildTreeDocumentUri(AUTHORITY, FOLDER_ID)
    }

    lateinit var directory: File

    // A cloud file: its descriptor can't seek, so the app has to download it first.
    var servesStreams = false

    var reportsSize = true
    var reportsLastModified = true

    var failsQuerying = false

    // A cursor without the size, name and date columns, as some providers return.
    var omitsColumns = false

    // ContentResolver then hands back no descriptor or stream at all.
    var returnsNoDescriptor = false

    var failsOpening = false

    // The stream opens, as it would after "wt" has truncated the file, but the first write throws.
    var failsWrites = false

    var failsCreating = false
    var failsDeleting = false

    val deleted = mutableListOf<String>()

    // Called on the thread that opens a document, so a test can act at that exact point (tap Cancel, change the file).
    var onOpen: (Uri) -> Unit = { }

    // endregion State

    // region Methods

    fun fileFor(uri: Uri): File = File(directory, DocumentsContract.getDocumentId(uri))

    override fun onCreate(): Boolean = true

    // A missing document has no row, which is how a test sees that it was deleted.
    override fun query(uri: Uri,
                       projection: Array<out String>?,
                       selection: String?,
                       selectionArgs: Array<out String>?,
                       sortOrder: String?): Cursor {
        if (failsQuerying) {
            throw IllegalStateException("Provider unavailable")
        }
        if (omitsColumns) {
            return MatrixCursor(arrayOf(DocumentsContract.Document.COLUMN_DOCUMENT_ID)).apply { addRow(arrayOf(DocumentsContract.getDocumentId(uri))) }
        }
        val columns = arrayOf(OpenableColumns.DISPLAY_NAME, OpenableColumns.SIZE, DocumentsContract.Document.COLUMN_LAST_MODIFIED)
        val cursor = MatrixCursor(columns)
        val file = fileFor(uri)
        if (file.exists()) {
            cursor.addRow(arrayOf<Any?>(file.name,
                                        if (reportsSize) file.length() else null,
                                        if (reportsLastModified) file.lastModified() else null))
        }
        return cursor
    }

    override fun openFile(uri: Uri,
                          mode: String): ParcelFileDescriptor? {
        if (returnsNoDescriptor) {
            return null
        }
        onOpen(uri)
        if (failsOpening) {
            throw FileNotFoundException("Provider unavailable")
        }
        val file = fileFor(uri)
        if (mode.contains('w') && failsWrites) {
            return ParcelFileDescriptor.open(file, ParcelFileDescriptor.MODE_READ_ONLY)
        }
        val descriptor = ParcelFileDescriptor.open(file, ParcelFileDescriptor.parseMode(mode))
        if (servesStreams && mode.contains('w') == false) {
            ShadowStreamingDescriptor.markStreaming(descriptor)
        }
        return descriptor
    }

    override fun call(method: String,
                      arg: String?,
                      extras: Bundle?): Bundle? {
        val uri = extras?.let { BundleCompat.getParcelable(it, EXTRA_URI, Uri::class.java) } ?: return null
        when (method) {
            METHOD_CREATE_DOCUMENT -> {
                if (failsCreating) {
                    return Bundle()
                }
                val name = checkNotNull(extras.getString(DocumentsContract.Document.COLUMN_DISPLAY_NAME))
                val created = DocumentsContract.buildDocumentUriUsingTree(uri, name)
                fileFor(created).createNewFile()
                return Bundle().apply { putParcelable(EXTRA_URI, created) }
            }
            METHOD_DELETE_DOCUMENT -> {
                if (failsDeleting) {
                    throw IllegalStateException("Delete refused")
                }
                deleted += DocumentsContract.getDocumentId(uri)
                fileFor(uri).delete()
            }
        }
        return null
    }

    override fun getType(uri: Uri): String = "application/octet-stream"

    override fun insert(uri: Uri,
                        values: ContentValues?): Uri = throw UnsupportedOperationException()

    override fun delete(uri: Uri,
                        selection: String?,
                        selectionArgs: Array<out String>?): Int = throw UnsupportedOperationException()

    override fun update(uri: Uri,
                        values: ContentValues?,
                        selection: String?,
                        selectionArgs: Array<out String>?): Int = throw UnsupportedOperationException()

    // endregion Methods
}
