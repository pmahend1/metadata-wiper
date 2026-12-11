package com.prateekmahendrakar.metadatawiper

import android.content.Context
import android.net.Uri
import androidx.core.content.FileProvider
import org.robolectric.annotation.Implementation
import org.robolectric.annotation.Implements
import java.io.File

/* FileProvider matches a file to its root with "/", so on Windows it finds none. This gives the URI it
   would for a file in the cache. SharedFileStoreTest checks the real one where the separator is "/". */
@Implements(FileProvider::class, isInAndroidSdk = false)
class ShadowFileProvider {

    // region Methods

    companion object {
        @Implementation
        @JvmStatic
        fun getUriForFile(context: Context,
                          authority: String,
                          file: File): Uri {
            return Uri.Builder()
                      .scheme("content")
                      .authority(authority)
                      .path(file.relativeTo(context.cacheDir).invariantSeparatorsPath)
                      .build()
        }
    }

    // endregion Methods
}
