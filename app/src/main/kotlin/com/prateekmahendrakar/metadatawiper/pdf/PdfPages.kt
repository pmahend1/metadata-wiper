package com.prateekmahendrakar.metadatawiper.pdf

import android.graphics.Bitmap
import android.graphics.Color
import android.graphics.pdf.PdfRenderer
import android.os.ParcelFileDescriptor
import androidx.core.graphics.createBitmap
import kotlin.math.max
import kotlin.math.roundToInt

/*
 * PdfRenderer wraps pdfium, which older Android versions don't guard against use from two
 * threads, so the verifier and the thumbnails take turns. A renderer also allows only one open
 * page at a time.
 */
object PdfPages {

    // region State

    private val lock = Any()

    // endregion State

    // region Methods

    // Takes ownership of the descriptor, which must be seekable. Throws IOException or SecurityException for a file pdfium can't open.
    fun <T> open(descriptor: ParcelFileDescriptor,
                 block: (PdfRenderer) -> T): T {
        synchronized(lock) {
            val renderer = try {
                PdfRenderer(descriptor)
            } catch (e: Exception) {
                descriptor.close()
                throw e
            }
            return renderer.use(block)
        }
    }

    // Page 1 on white, scaled so its longer side is maxSide pixels. Call inside open.
    fun renderFirstPage(renderer: PdfRenderer,
                        maxSide: Int): Bitmap {
        renderer.openPage(0).use { page ->
            val scale = maxSide.toFloat() / max(page.width, page.height).coerceAtLeast(1)
            val width = (page.width * scale).roundToInt().coerceAtLeast(1)
            val height = (page.height * scale).roundToInt().coerceAtLeast(1)
            val bitmap = createBitmap(width, height)
            bitmap.eraseColor(Color.WHITE)
            page.render(bitmap, null, null, PdfRenderer.Page.RENDER_MODE_FOR_DISPLAY)
            return bitmap
        }
    }

    // endregion Methods
}
