package com.prateekmahendrakar.metadatawiper.metadata.gif

import com.prateekmahendrakar.metadatawiper.metadata.FileFormat
import com.prateekmahendrakar.metadatawiper.metadata.FormatHandler
import com.prateekmahendrakar.metadatawiper.metadata.InspectionResult
import com.prateekmahendrakar.metadatawiper.metadata.MetadataCategory
import com.prateekmahendrakar.metadatawiper.metadata.MetadataItem
import com.prateekmahendrakar.metadatawiper.metadata.MetadataLabel
import com.prateekmahendrakar.metadatawiper.metadata.StripOptions
import com.prateekmahendrakar.metadatawiper.metadata.StripReport
import com.prateekmahendrakar.metadatawiper.metadata.io.BinaryReader
import com.prateekmahendrakar.metadatawiper.metadata.io.FileSpan
import java.io.ByteArrayOutputStream
import java.io.OutputStream
import java.nio.channels.SeekableByteChannel
import java.util.Locale

/*
 * Rewrites a GIF keeping the header, frames, frame timing, plain-text overlays (they're drawn
 * as part of the picture), the looping extensions and, by option, the ICC profile. Comments,
 * XMP, other application extensions and anything after the trailer are dropped. Frames are
 * copied byte for byte, so the LZW data is never re-encoded.
 */
class GifHandler : FormatHandler {

    // region State

    override val format = FileFormat.Gif

    private val copiedKinds = setOf(GifBlockKind.Header,
                                    GifBlockKind.Image,
                                    GifBlockKind.GraphicControl,
                                    GifBlockKind.PlainText,
                                    GifBlockKind.Trailer)

    private val loopingApplicationIds = setOf("NETSCAPE2.0", "ANIMEXTS1.0")

    private companion object {
        const val ICC_APPLICATION_ID = "ICCRGBG1012"
        const val XMP_APPLICATION_ID = "XMP DataXMP"
        const val EXTENSION_LABEL_OFFSET = 1L
        const val COMMENT_DATA_OFFSET = 2L
        const val MAX_COMMENT_LENGTH = 200

        // The introducer, label and identifier. Sub-blocks follow: a loop count, then sometimes a buffer size.
        const val APPLICATION_HEADER_SIZE = 14L
        const val SUB_BLOCK_ID_MASK = 0x07
        private val loopingSubBlockSizes = mapOf(1 to 3, 2 to 5)
    }

    // endregion State

    // region Methods

    override fun inspect(input: SeekableByteChannel): InspectionResult {
        val reader = BinaryReader(input)
        val blocks = GifBlockReader(reader).read()
        return InspectionResult(format, findItems(reader, blocks))
    }

    // The whole file is parsed before the first byte is written, so a malformed file produces no output.
    override fun strip(input: SeekableByteChannel,
                       output: OutputStream,
                       options: StripOptions): StripReport {
        val reader = BinaryReader(input)
        val blocks = GifBlockReader(reader).read()
        val items = findItems(reader, blocks)

        for (block in blocks) {
            if (isLooping(block)) {
                writeLooping(reader, block, output)
            } else if (isKept(block, options)) {
                reader.copyTo(output, block.start, block.end)
            }
        }

        return StripReport.of(items, emptyList(), options, orientationWritten = false)
    }

    private fun isKept(block: GifBlock,
                       options: StripOptions): Boolean {
        if (block.kind in copiedKinds) {
            return true
        }
        return block.kind == GifBlockKind.Application && block.applicationId == ICC_APPLICATION_ID && options.keepColorProfile
    }

    private fun isLooping(block: GifBlock): Boolean = block.kind == GifBlockKind.Application && block.applicationId in loopingApplicationIds

    private fun writeLooping(reader: BinaryReader,
                             block: GifBlock,
                             output: OutputStream) {
        val subBlocks = loopingSubBlocks(reader, block)
        if (subBlocks.isEmpty()) {
            return
        }
        reader.copyTo(output, block.start, block.start + APPLICATION_HEADER_SIZE)
        subBlocks.forEach { reader.copyTo(output, it.start, it.end) }
        output.write(0)
    }

    // Only the sub-blocks that control looping, each with its size byte.
    private fun loopingSubBlocks(reader: BinaryReader,
                                 block: GifBlock): List<FileSpan> {
        val found = mutableListOf<FileSpan>()
        var position = block.start + APPLICATION_HEADER_SIZE
        reader.seek(position)
        var size = reader.readU8()
        while (size != 0) {
            val end = position + 1 + size
            if (loopingSubBlockSizes[reader.readU8() and SUB_BLOCK_ID_MASK] == size) {
                found += FileSpan(position, end)
            }
            position = end
            reader.seek(position)
            size = reader.readU8()
        }
        return found
    }

    private fun loopingItems(reader: BinaryReader,
                             block: GifBlock): List<MetadataItem> {
        val written = APPLICATION_HEADER_SIZE + loopingSubBlocks(reader, block).sumOf { it.length } + 1
        val extra = block.end - block.start - written
        return if (extra == 0L) emptyList() else listOf(MetadataItem(MetadataCategory.Other, MetadataLabel.APPLICATION_EXTENSION, block.applicationId, extra))
    }

    private fun findItems(reader: BinaryReader,
                          blocks: List<GifBlock>): List<MetadataItem> {
        val items = mutableListOf<MetadataItem>()
        for (block in blocks) {
            val size = block.end - block.start
            when (block.kind) {
                in copiedKinds -> continue
                GifBlockKind.Comment -> items += MetadataItem(MetadataCategory.Other, MetadataLabel.COMMENT, readComment(reader, block), size)
                GifBlockKind.OtherExtension -> items += MetadataItem(MetadataCategory.Other,
                                                                     MetadataLabel.EXTENSION,
                                                                     extensionLabel(reader, block),
                                                                     size)
                GifBlockKind.Application -> items += when (block.applicationId) {
                    in loopingApplicationIds -> loopingItems(reader, block)
                    ICC_APPLICATION_ID -> listOf(MetadataItem(MetadataCategory.ColorProfile, MetadataLabel.ICC_PROFILE, byteSize = size))
                    XMP_APPLICATION_ID -> listOf(MetadataItem(MetadataCategory.Other, MetadataLabel.XMP, byteSize = size))
                    else -> listOf(MetadataItem(MetadataCategory.Other,
                                                MetadataLabel.APPLICATION_EXTENSION,
                                                block.applicationId.trim(),
                                                size))
                }
                else -> continue
            }
        }

        val trailerSize = reader.size - blocks.last().end
        if (trailerSize > 0) {
            items += MetadataItem(MetadataCategory.EmbeddedMedia, MetadataLabel.TRAILING_DATA, byteSize = trailerSize)
        }
        return items
    }

    // A comment is split across sub-blocks of up to 255 bytes; only the start is needed for display.
    private fun readComment(reader: BinaryReader,
                            block: GifBlock): String {
        val text = ByteArrayOutputStream()
        reader.seek(block.start + COMMENT_DATA_OFFSET)
        var size = reader.readU8()
        while (size != 0 && text.size() < MAX_COMMENT_LENGTH) {
            text.write(reader.readBytes(size))
            size = reader.readU8()
        }
        return String(text.toByteArray(), Charsets.UTF_8).take(MAX_COMMENT_LENGTH)
                                                         .trim { it.isWhitespace() || it == '\u0000' }
    }

    private fun extensionLabel(reader: BinaryReader,
                               block: GifBlock): String {
        reader.seek(block.start + EXTENSION_LABEL_OFFSET)
        return "0x%02X".format(Locale.ROOT, reader.readU8())
    }

    // endregion Methods
}
