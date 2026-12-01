package com.prateekmahendrakar.metadatawiper.metadata.cover

import com.prateekmahendrakar.metadatawiper.metadata.MetadataItem
import com.prateekmahendrakar.metadatawiper.metadata.StripOptions
import java.nio.ByteBuffer

/*
 * A picture in the layout FLAC's PICTURE block uses, which Ogg Vorbis and Opus also carry,
 * base64-encoded, as a METADATA_BLOCK_PICTURE comment: picture type, MIME type, description,
 * dimensions, then the image itself. Only the image changes when it's cleaned; the rest is
 * copied as it was, apart from anything after the image, which is dropped.
 */
class FlacPicture private constructor(private val bytes: ByteArray,
                                      val type: Int,
                                      val description: String,
                                      private val imageStart: Int,
                                      private val imageEnd: Int) {

    // region State

    val image: ByteArray
        get() = bytes.copyOfRange(imageStart, imageEnd)

    companion object {
        private const val LENGTH_SIZE = 4

        // Width, height, colour depth and the number of indexed colours.
        private const val DIMENSIONS_SIZE = 16

        // Null when the lengths inside don't fit in [bytes].
        fun parse(bytes: ByteArray): FlacPicture? {
            val buffer = ByteBuffer.wrap(bytes)
            if (buffer.remaining() < LENGTH_SIZE) {
                return null
            }
            val type = buffer.int
            skipField(buffer) ?: return null
            val description = skipField(buffer) ?: return null
            if (buffer.remaining() < DIMENSIONS_SIZE + LENGTH_SIZE) {
                return null
            }
            buffer.position(buffer.position() + DIMENSIONS_SIZE)
            val imageLength = buffer.int.toLong() and 0xFFFFFFFFL
            if (imageLength > buffer.remaining()) {
                return null
            }
            val imageStart = buffer.position()
            return FlacPicture(bytes, type, String(description, Charsets.UTF_8), imageStart, imageStart + imageLength.toInt())
        }

        // A length-prefixed field's bytes, leaving [buffer] after it; null when it doesn't fit.
        private fun skipField(buffer: ByteBuffer): ByteArray? {
            if (buffer.remaining() < LENGTH_SIZE) {
                return null
            }
            val length = buffer.int.toLong() and 0xFFFFFFFFL
            if (length > buffer.remaining()) {
                return null
            }
            val field = ByteArray(length.toInt())
            buffer.get(field)
            return field
        }
    }

    // endregion State

    // region Methods

    // The image's own metadata, or null when it isn't a picture CoverArt can keep.
    fun coverItems(): List<MetadataItem>? = CoverArt.inspect(image)

    // The whole structure again with the image cleaned, or null when the image can't be kept.
    fun cleaned(options: StripOptions): ByteArray? {
        val cleanedImage = CoverArt.clean(image, options) ?: return null
        val length = ByteBuffer.allocate(LENGTH_SIZE).putInt(cleanedImage.size).array()
        return bytes.copyOf(imageStart - LENGTH_SIZE) + length + cleanedImage
    }

    // endregion Methods
}
