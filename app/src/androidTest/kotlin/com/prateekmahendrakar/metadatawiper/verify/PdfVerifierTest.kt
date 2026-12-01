package com.prateekmahendrakar.metadatawiper.verify

import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import com.prateekmahendrakar.metadatawiper.MediaFixtures
import com.prateekmahendrakar.metadatawiper.metadata.StripOptions
import com.prateekmahendrakar.metadatawiper.metadata.pdf.PdfHandler
import org.junit.Assert.assertEquals
import org.junit.Test
import org.junit.runner.RunWith
import java.io.File
import java.nio.channels.FileChannel

@RunWith(AndroidJUnit4::class)
class PdfVerifierTest {

    // region State

    private val verifier = PdfVerifier()
    private val handler = PdfHandler()
    private val cacheDir = InstrumentationRegistry.getInstrumentation().targetContext.cacheDir
    private val fixtures = listOf("pdf-info-revised.pdf", "pdf-objstm.pdf", "pdf-linearized.pdf")

    // endregion State

    // region Methods

    @Test
    fun passesStrippedFixtures() {
        for (name in fixtures) {
            assertEquals(name, DecodeCheck.Passed, strip(name) { cleaned, pageCount -> verifier.verify(cleaned, pageCount) })
        }
    }

    @Test
    fun failsATruncatedCopy() {
        val check = strip("pdf-info-revised.pdf") { cleaned, pageCount ->
            cleaned.writeBytes(cleaned.readBytes().copyOf(cleaned.length().toInt() / 2))
            verifier.verify(cleaned, pageCount)
        }
        assertEquals(DecodeCheck.Failed, check)
    }

    @Test
    fun failsWhenAPageIsMissing() {
        assertEquals(DecodeCheck.Failed, strip("pdf-info-revised.pdf") { cleaned, pageCount -> verifier.verify(cleaned, pageCount + 1) })
    }

    @Test
    fun skipsWithoutAPageCount() {
        assertEquals(DecodeCheck.Skipped, strip("pdf-info-revised.pdf") { cleaned, _ -> verifier.verify(cleaned, null) })
    }

    private fun strip(name: String,
                      block: (File, Int) -> DecodeCheck): DecodeCheck {
        val original = MediaFixtures.copyToCache(name)
        val cleaned = File.createTempFile("cleaned", name, cacheDir)
        try {
            return FileChannel.open(original.toPath()).use { channel ->
                val pageCount = checkNotNull(handler.inspect(channel).pageCount)
                cleaned.outputStream().use { handler.strip(channel, it, StripOptions()) }
                block(cleaned, pageCount)
            }
        } finally {
            original.delete()
            cleaned.delete()
        }
    }

    // endregion Methods
}
