package com.prateekmahendrakar.metadatawiper.verify

import android.graphics.Bitmap
import com.prateekmahendrakar.metadatawiper.Fixtures
import com.prateekmahendrakar.metadatawiper.metadata.FileFormat
import org.junit.Assert.assertEquals
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.GraphicsMode
import java.io.File
import java.nio.channels.FileChannel

@RunWith(RobolectricTestRunner::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
class DecodeVerifierTest {

    // region State

    @get:Rule
    val folder = TemporaryFolder()

    private val verifier = DecodeVerifier()

    // endregion State

    // region Methods

    @Test
    fun aCleanedPhotoOfTheSameSizePasses() {
        val original = Fixtures.copy("jpeg-camera.jpg", folder.root)
        val cleaned = Fixtures.copy("jpeg-clean.jpg", folder.root)

        assertEquals(DecodeCheck.Passed, verify(FileFormat.Jpeg, original, cleaned))
    }

    @Test
    fun aCleanedPhotoOfAnotherSizeFails() {
        val original = Fixtures.copy("jpeg-camera.jpg", folder.root)
        val cleaned = folder.newFile("small.jpg").apply {
            outputStream().use { Bitmap.createBitmap(8, 8, Bitmap.Config.ARGB_8888).compress(Bitmap.CompressFormat.JPEG, 90, it) }
        }

        assertEquals(DecodeCheck.Failed, verify(FileFormat.Jpeg, original, cleaned))
    }

    @Test
    fun aCleanedFileThatIsNotAnImageFails() {
        val original = Fixtures.copy("png-metadata.png", folder.root)
        val cleaned = Fixtures.copy("pdf-info-revised.pdf", folder.root)

        assertEquals(DecodeCheck.Failed, verify(FileFormat.Png, original, cleaned))
    }

    // Nothing is proven for a format the platform can't decode, or an original it can't read either.
    @Test
    fun anythingElseIsSkipped() {
        val unreadable = folder.newFile("unreadable.bin").apply { writeBytes(ByteArray(16)) }
        val photo = Fixtures.copy("jpeg-camera.jpg", folder.root)

        FileFormat.entries.forEach { assertEquals("$it", DecodeCheck.Skipped, verify(it, unreadable, unreadable)) }
        assertEquals(DecodeCheck.Skipped, verify(FileFormat.Tiff, photo, photo))
    }

    private fun verify(format: FileFormat,
                       original: File,
                       cleaned: File): DecodeCheck = FileChannel.open(original.toPath()).use { verifier.verify(format, it, cleaned) }

    // endregion Methods
}
