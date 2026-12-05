package com.prateekmahendrakar.metadatawiper.wipe

import android.webkit.MimeTypeMap
import androidx.test.ext.junit.runners.AndroidJUnit4
import com.prateekmahendrakar.metadatawiper.metadata.FileFormat
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith

@RunWith(AndroidJUnit4::class)
class OutputMimeTypeTest {

    // region Methods

    /*
     * The storage provider's own test: when it fails, a name clash gives "clip.wav (1)" instead of
     * "clip (1).wav". Extensions the device doesn't know (AVIF on Android 11, for one) can't pass with
     * any MIME type, so they're left out.
     */
    @Test
    fun everyFormatsMimeTypeMatchesItsExtensionOnThisDevice() {
        val table = MimeTypeMap.getSingleton()
        val mismatches = FileFormat.entries
            .filter { it != FileFormat.Unknown && table.hasExtension(it.extension) }
            .map { format ->
                val mimeType = OutputMimeType.of("clip.${format.extension}", format)
                val matches = table.getMimeTypeFromExtension(format.extension) == mimeType ||
                              table.getExtensionFromMimeType(mimeType) == format.extension
                "$format: $mimeType, table has ${table.getMimeTypeFromExtension(format.extension)}" to matches
            }
            .filter { it.second == false }
            .map { it.first }
        assertTrue(mismatches.joinToString("\n"), mismatches.isEmpty())
    }

    // endregion Methods
}
