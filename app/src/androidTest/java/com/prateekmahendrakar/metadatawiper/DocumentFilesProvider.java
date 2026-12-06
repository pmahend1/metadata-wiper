package com.prateekmahendrakar.metadatawiper;

import android.content.ContentProvider;
import android.content.ContentValues;
import android.database.Cursor;
import android.database.MatrixCursor;
import android.net.Uri;
import android.os.Bundle;
import android.os.ParcelFileDescriptor;
import android.provider.OpenableColumns;

import java.io.File;
import java.io.FileNotFoundException;

/*
 * Stands in for a documents provider: files that can be queried for their size, opened for
 * writing with "wt", and deleted through DocumentsContract.deleteDocument. A real
 * DocumentsProvider must be guarded by MANAGE_DOCUMENTS, which the app under test can't hold,
 * so this answers the delete call itself.
 *
 * Java, not Kotlin: providers run in the test package's own process, which has no Kotlin
 * standard library.
 */
public class DocumentFilesProvider extends ContentProvider {

    // region State

    public static final String AUTHORITY = "com.prateekmahendrakar.metadatawiper.test.documents";

    // DocumentsContract.METHOD_DELETE_DOCUMENT and EXTRA_URI, which are hidden.
    private static final String METHOD_DELETE_DOCUMENT = "android:deleteDocument";
    private static final String EXTRA_URI = "uri";

    // endregion State

    // region Methods

    public static Uri uriFor(String name) {
        return Uri.parse("content://" + AUTHORITY + "/" + name);
    }

    @Override
    public boolean onCreate() {
        return true;
    }

    // A missing document has no row, which is how a test sees that it was deleted.
    @Override
    public Cursor query(Uri uri,
                        String[] projection,
                        String selection,
                        String[] selectionArgs,
                        String sortOrder) {
        MatrixCursor cursor = new MatrixCursor(new String[] { OpenableColumns.DISPLAY_NAME, OpenableColumns.SIZE });
        File file = fileFor(uri);
        if (file.exists()) {
            cursor.addRow(new Object[] { file.getName(), file.length() });
        }
        return cursor;
    }

    @Override
    public ParcelFileDescriptor openFile(Uri uri,
                                         String mode) throws FileNotFoundException {
        return ParcelFileDescriptor.open(fileFor(uri), ParcelFileDescriptor.parseMode(mode));
    }

    @Override
    public Bundle call(String method,
                       String arg,
                       Bundle extras) {
        if (METHOD_DELETE_DOCUMENT.equals(method) && extras != null) {
            Uri uri = extras.getParcelable(EXTRA_URI);
            if (uri != null) {
                fileFor(uri).delete();
            }
        }
        return null;
    }

    @Override
    public String getType(Uri uri) {
        return "application/octet-stream";
    }

    @Override
    public Uri insert(Uri uri,
                      ContentValues values) {
        throw new UnsupportedOperationException();
    }

    @Override
    public int delete(Uri uri,
                      String selection,
                      String[] selectionArgs) {
        throw new UnsupportedOperationException();
    }

    @Override
    public int update(Uri uri,
                      ContentValues values,
                      String selection,
                      String[] selectionArgs) {
        throw new UnsupportedOperationException();
    }

    private File fileFor(Uri uri) {
        File directory = new File(getContext().getFilesDir(), "documents");
        directory.mkdirs();
        return new File(directory, uri.getLastPathSegment());
    }

    // endregion Methods
}
