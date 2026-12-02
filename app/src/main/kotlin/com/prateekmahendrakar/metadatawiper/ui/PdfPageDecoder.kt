package com.prateekmahendrakar.metadatawiper.ui

import android.net.Uri
import androidx.core.graphics.drawable.toDrawable
import coil.ImageLoader
import coil.decode.ContentMetadata
import coil.decode.DecodeResult
import coil.decode.Decoder
import coil.fetch.SourceResult
import coil.request.Options
import coil.size.pxOrElse
import com.prateekmahendrakar.metadatawiper.pdf.PdfPages
import kotlinx.coroutines.runInterruptible
import java.io.IOException
import kotlin.math.max

/*
 * Renders page 1 of a PDF on the device for its tile. PdfRenderer needs a seekable file, so a
 * provider that only streams (most cloud files) fails here, and the tile shows its icon instead.
 */
class PdfPageDecoder(private val uri: Uri,
                     private val options: Options) : Decoder {

    // region State

    private companion object {
        const val DEFAULT_SIDE = 256
        const val MAX_SIDE = 1024

        // The tile crops the page, so its shorter side needs to cover the tile too.
        const val CROP_SCALE = 2
    }

    // endregion State

    // region Methods

    override suspend fun decode(): DecodeResult = runInterruptible {
        val descriptor = options.context.contentResolver.openFileDescriptor(uri, "r") ?: throw IOException("No descriptor")
        if (descriptor.statSize < 0) {
            descriptor.close()
            throw IOException("Not seekable")
        }
        val maxSide = max(options.size.width.pxOrElse { DEFAULT_SIDE }, options.size.height.pxOrElse { DEFAULT_SIDE }) * CROP_SCALE
        val bitmap = PdfPages.open(descriptor) { PdfPages.renderFirstPage(it, maxSide.coerceIn(1, MAX_SIDE)) }
        DecodeResult(bitmap.toDrawable(options.context.resources), isSampled = true)
    }

    // endregion Methods

    class Factory : Decoder.Factory {

        // region Methods

        override fun create(result: SourceResult,
                            options: Options,
                            imageLoader: ImageLoader): Decoder? {
            val uri = (result.source.metadata as? ContentMetadata)?.uri ?: return null
            return PdfPageDecoder(uri, options)
        }

        // endregion Methods
    }
}
