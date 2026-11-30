package com.prateekmahendrakar.metadatawiper.metadata.matroska

import com.prateekmahendrakar.metadatawiper.metadata.MetadataCategory
import com.prateekmahendrakar.metadatawiper.metadata.MetadataItem
import com.prateekmahendrakar.metadatawiper.metadata.MetadataLabel
import com.prateekmahendrakar.metadatawiper.metadata.StripOptions
import com.prateekmahendrakar.metadatawiper.metadata.cover.CoverArt
import com.prateekmahendrakar.metadatawiper.metadata.ebml.EbmlElement
import com.prateekmahendrakar.metadatawiper.metadata.ebml.EbmlId
import com.prateekmahendrakar.metadatawiper.metadata.ebml.EbmlReader
import com.prateekmahendrakar.metadatawiper.metadata.ebml.EbmlWriter

/*
 * Matroska has no cover art field: players show an attached picture with one of the names the
 * specification reserves for covers. Only those are kept, so a kept file name can't say anything
 * about who made the file. The attachment is rewritten in place with its name, type, UID and
 * cleaned picture, and a Void for the rest; its description goes.
 */
class CoverAttachment(private val ebml: EbmlReader) {

    // region State

    private val coverNames = listOf("cover", "small_cover", "cover_land", "small_cover_land").flatMap { listOf("$it.jpg", "$it.png") }

    private val coverMediaTypes = setOf("image/jpeg", "image/png")

    // endregion State

    // region Methods

    // Null when [file] isn't a cover, or its picture isn't one CoverArt can clean or doesn't fit back.
    fun keep(file: EbmlElement,
             children: List<EbmlElement>,
             options: StripOptions): KeptCover? {
        val name = children.firstOrNull { it.id == EbmlId.FILE_NAME }?.let { text(it) } ?: return null
        val mediaType = children.firstOrNull { it.id == EbmlId.FILE_MEDIA_TYPE }?.let { text(it) } ?: return null
        val data = children.firstOrNull { it.id == EbmlId.FILE_DATA } ?: return null
        if (name.lowercase() !in coverNames || mediaType.lowercase() !in coverMediaTypes || data.dataLength > CoverArt.MAX_SIZE) {
            return null
        }
        val image = ebml.readBytes(data)
        val contents = CoverArt.inspect(image) ?: return null
        val cleaned = CoverArt.clean(image, options) ?: return null

        val uid = children.firstOrNull { it.id == EbmlId.FILE_UID && it.dataLength <= Long.SIZE_BYTES }
        val content = EbmlWriter.text(EbmlId.FILE_NAME, name) +
                      EbmlWriter.text(EbmlId.FILE_MEDIA_TYPE, mediaType) +
                      EbmlWriter.element(EbmlId.FILE_DATA, cleaned) +
                      (uid?.let { EbmlWriter.unsigned(EbmlId.FILE_UID, ebml.readUnsigned(it)) } ?: ByteArray(0))
        val rewrite = EbmlWriter.rewrite(file, content) ?: return null
        val item = MetadataItem(MetadataCategory.MediaInfo, MetadataLabel.COVER_ART, name, file.span.length)
        return KeptCover(listOf(item) + contents, rewrite)
    }

    private fun text(element: EbmlElement): String = ebml.readText(element).substringBefore('\u0000')

    // endregion Methods
}
