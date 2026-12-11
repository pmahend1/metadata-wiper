package com.prateekmahendrakar.metadatawiper.share

import android.content.Intent
import android.net.Uri
import androidx.core.content.IntentCompat
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner

@RunWith(RobolectricTestRunner::class)
class ShareIntentsTest {

    // region State

    private val first = Uri.parse("content://provider/shared/0/a.jpg")
    private val second = Uri.parse("content://provider/shared/1/b.jpg")

    // endregion State

    // region Methods

    @Test
    fun filesSharedInAreReadFromTheIntent() {
        val single = Intent(Intent.ACTION_SEND).putExtra(Intent.EXTRA_STREAM, first)
        val multiple = Intent(Intent.ACTION_SEND_MULTIPLE).putParcelableArrayListExtra(Intent.EXTRA_STREAM, arrayListOf(first, second))

        assertEquals(listOf(first), ShareIntents.urisFrom(single))
        assertEquals(listOf(first, second), ShareIntents.urisFrom(multiple))
        assertEquals(emptyList<Uri>(), ShareIntents.urisFrom(Intent(Intent.ACTION_SEND)))
        assertEquals(emptyList<Uri>(), ShareIntents.urisFrom(Intent(Intent.ACTION_MAIN)))
    }

    @Test
    fun oneFileIsSentWithAReadGrant() {
        val send = sendIntentOf(ShareIntents.chooserFor(PendingShare(listOf(first), "image/jpeg"), "Share"))

        assertEquals(Intent.ACTION_SEND, send.action)
        assertEquals("image/jpeg", send.type)
        assertEquals(first, IntentCompat.getParcelableExtra(send, Intent.EXTRA_STREAM, Uri::class.java))
        assertEquals(1, send.clipData!!.itemCount)
        assertTrue(send.flags and Intent.FLAG_GRANT_READ_URI_PERMISSION != 0)
    }

    @Test
    fun severalFilesAreAllGranted() {
        val send = sendIntentOf(ShareIntents.chooserFor(PendingShare(listOf(first, second), "image/*"), "Share"))

        assertEquals(Intent.ACTION_SEND_MULTIPLE, send.action)
        assertEquals(listOf(first, second), IntentCompat.getParcelableArrayListExtra(send, Intent.EXTRA_STREAM, Uri::class.java))
        assertEquals(listOf(first, second), (0 until send.clipData!!.itemCount).map { send.clipData!!.getItemAt(it).uri })
    }

    private fun sendIntentOf(chooser: Intent): Intent {
        assertEquals(Intent.ACTION_CHOOSER, chooser.action)
        return checkNotNull(IntentCompat.getParcelableExtra(chooser, Intent.EXTRA_INTENT, Intent::class.java))
    }

    // endregion Methods
}
