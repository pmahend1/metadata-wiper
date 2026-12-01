package com.prateekmahendrakar.metadatawiper.metadata.ogg

import com.prateekmahendrakar.metadatawiper.metadata.MalformedFileException
import com.prateekmahendrakar.metadatawiper.metadata.MetadataCategory
import com.prateekmahendrakar.metadatawiper.metadata.MetadataItem
import com.prateekmahendrakar.metadatawiper.metadata.MetadataLabel
import com.prateekmahendrakar.metadatawiper.metadata.MetadataWarning
import com.prateekmahendrakar.metadatawiper.metadata.StripOptions
import com.prateekmahendrakar.metadatawiper.metadata.UnsupportedFileException
import com.prateekmahendrakar.metadatawiper.metadata.UnsupportedReason
import com.prateekmahendrakar.metadatawiper.metadata.audiotag.VorbisCommentPlanner
import com.prateekmahendrakar.metadatawiper.metadata.audiotag.VorbisCommentReader
import com.prateekmahendrakar.metadatawiper.metadata.io.BinaryReader
import java.io.ByteArrayOutputStream
import java.nio.channels.SeekableByteChannel

/*
 * Works out what an Ogg Vorbis or Opus file holds and how a strip rewrites it. Only the
 * comment header holds metadata. Each link of a chained file gets its comment rewritten
 * (with StripOptions.keepMediaInfo, its song info and cleaned cover stay, as in FLAC) and its
 * header pages laid out again. The pages after them keep their payload, lacing and granule
 * positions, and only their sequence numbers and CRCs change. Every page's CRC is checked
 * here, before anything is written.
 */
class OggStripPlanner(input: SeekableByteChannel,
                      private val options: StripOptions) {

    // region State

    private val reader = BinaryReader(input)
    private val pages = OggPageReader(reader)

    private val items = mutableListOf<MetadataItem>()
    private val warnings = linkedSetOf<MetadataWarning>()

    private companion object {
        const val SCAN_CHUNK_SIZE = 1024 * 1024
    }

    // endregion State

    // region Methods

    fun plan(): OggStripPlan {
        val links = mutableListOf<OggLinkPlan>()
        var link: OggLink? = null
        var position = 0L
        while (true) {
            val page = pages.read(position) ?: break
            val current = link
            if (page.isBeginning) {
                if (current != null && current.hasOnlyIdentification) {
                    throw UnsupportedFileException(UnsupportedReason.NotYetSupported, "Multiplexed Ogg streams aren't supported")
                }
                current?.let { links += planLink(it) }
                link = OggLink(page)
            } else {
                if (current == null) {
                    throw MalformedFileException("Ogg file doesn't start with a beginning-of-stream page")
                }
                current.add(page)
            }
            position = page.span.end
        }
        links += planLink(link ?: throw MalformedFileException("No Ogg page at the start of the file"))

        if (position < reader.size) {
            requireNoLaterPage(position)
            items += MetadataItem(MetadataCategory.EmbeddedMedia, MetadataLabel.AFTER_AUDIO, byteSize = reader.size - position)
        }
        return OggStripPlan(items, warnings.toList(), links, position)
    }

    private fun planLink(link: OggLink): OggLinkPlan {
        val headerSpan = link.headerSpan ?: throw MalformedFileException("Ogg stream ends before its headers")
        val codec = link.codec
        val comment = link.headerPackets.first()
        val body = comment.copyOfRange(codec.commentPrefix.length, comment.size)
        val plan = VorbisCommentPlanner.plan(body, options)
        items += plan.items
        warnings += plan.warnings
        reportDataAfterComment(codec, body)

        val packets = listOf(rewrittenComment(codec, plan.rewritten, comment.size)) + link.headerPackets.drop(1)
        val lastPageFlags = if (link.lastHeaderPageEndsStream) OggPage.END_OF_STREAM else 0
        val headerPages = OggPageWriter.paginate(packets, link.serial, link.identificationSequence + 1, lastPageFlags)
        val lastSequence = link.identificationSequence + headerPages.size
        return OggLinkPlan(headerSpan, concatenated(headerPages), link.end, lastSequence - link.lastHeaderSequence)
    }

    // Opus lets an app store binary data after the comments, and anything there goes with them.
    private fun reportDataAfterComment(codec: OggCodec,
                                       body: ByteArray) {
        val comment = VorbisCommentReader.read(body)
        val extra = body.size - comment.length - codec.commentSuffix.size
        if (comment.isDamaged == false && extra > 0) {
            items += MetadataItem(MetadataCategory.Other, MetadataLabel.LEFTOVER_DATA, byteSize = extra.toLong())
        }
    }

    // A cleaned file may never be larger than the original, so kept fields that would grow the comment are dropped too.
    private fun rewrittenComment(codec: OggCodec,
                                 keptBody: ByteArray?,
                                 originalSize: Int): ByteArray {
        val prefix = codec.commentPrefix.toByteArray(Charsets.ISO_8859_1)
        val kept = keptBody?.let { prefix + it + codec.commentSuffix }
        if (kept != null && kept.size <= originalSize) {
            return kept
        }
        return prefix + VorbisCommentReader.write(ByteArray(0), emptyList()) + codec.commentSuffix
    }

    /*
     * The walk stops at the first byte that isn't a whole page, and everything from there on
     * is cut. That's only safe when no page follows, so a capture pattern further on means
     * damage in the middle of the audio, not data after it.
     */
    private fun requireNoLaterPage(position: Long) {
        val pattern = OggPage.CAPTURE_PATTERN.toByteArray(Charsets.US_ASCII)
        var start = position + 1
        while (start + pattern.size <= reader.size) {
            reader.seek(start)
            val chunk = reader.readBytes(minOf(SCAN_CHUNK_SIZE.toLong(), reader.remaining).toInt())
            if (indexOf(chunk, pattern) != -1) {
                throw MalformedFileException("Unexpected data between Ogg pages at offset $position")
            }
            start += chunk.size - pattern.size + 1
        }
    }

    private fun indexOf(bytes: ByteArray,
                        pattern: ByteArray): Int {
        return (0..bytes.size - pattern.size).firstOrNull { start -> pattern.indices.all { bytes[start + it] == pattern[it] } } ?: -1
    }

    private fun concatenated(pages: List<ByteArray>): ByteArray {
        val output = ByteArrayOutputStream(pages.sumOf { it.size })
        pages.forEach { output.write(it) }
        return output.toByteArray()
    }

    // endregion Methods
}
