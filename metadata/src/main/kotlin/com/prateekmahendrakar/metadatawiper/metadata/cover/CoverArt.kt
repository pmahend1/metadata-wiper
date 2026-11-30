package com.prateekmahendrakar.metadatawiper.metadata.cover

import com.prateekmahendrakar.metadatawiper.metadata.FormatDetector
import com.prateekmahendrakar.metadatawiper.metadata.FormatHandler
import com.prateekmahendrakar.metadatawiper.metadata.MalformedFileException
import com.prateekmahendrakar.metadatawiper.metadata.MetadataItem
import com.prateekmahendrakar.metadatawiper.metadata.StripOptions
import com.prateekmahendrakar.metadatawiper.metadata.UnsupportedFileException
import com.prateekmahendrakar.metadatawiper.metadata.io.ByteArrayChannel
import com.prateekmahendrakar.metadatawiper.metadata.jpeg.JpegHandler
import com.prateekmahendrakar.metadatawiper.metadata.png.PngHandler
import java.io.ByteArrayOutputStream

/*
 * Cover art is a picture inside a song or movie, and it can be a phone photo with its own GPS
 * and camera details. It's only kept when it's a JPEG or PNG this app can clean, and then it's
 * kept cleaned. Anything else, or anything too large to clean in memory, is removed instead.
 */
object CoverArt {

    // region State

    const val MAX_SIZE = 16 * 1024 * 1024

    private val handlers = listOf(JpegHandler(), PngHandler())

    // endregion State

    // region Methods

    // The picture's own metadata, or null when the picture can't be kept.
    fun inspect(image: ByteArray): List<MetadataItem>? {
        val handler = handlerFor(image) ?: return null
        return try {
            handler.inspect(ByteArrayChannel(image)).items
        } catch (_: MalformedFileException) {
            null
        } catch (_: UnsupportedFileException) {
            null
        }
    }

    // The picture with only what [options] keeps of its own metadata, or null when it can't be kept.
    fun clean(image: ByteArray,
              options: StripOptions): ByteArray? {
        val handler = handlerFor(image) ?: return null
        return try {
            if (handler.inspect(ByteArrayChannel(image)).items.all { options.keeps(it) }) {
                return image
            }
            val output = ByteArrayOutputStream(image.size)
            handler.strip(ByteArrayChannel(image), output, options)
            output.toByteArray()
        } catch (_: MalformedFileException) {
            null
        } catch (_: UnsupportedFileException) {
            null
        }
    }

    private fun handlerFor(image: ByteArray): FormatHandler? {
        if (image.size > MAX_SIZE) {
            return null
        }
        val format = FormatDetector.detect(ByteArrayChannel(image))
        return handlers.firstOrNull { it.format == format }
    }

    // endregion Methods
}
