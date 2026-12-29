package com.prateekmahendrakar.metadatawiper.metadata.avi

import com.prateekmahendrakar.metadatawiper.metadata.MalformedFileException
import com.prateekmahendrakar.metadatawiper.metadata.MetadataCategory
import com.prateekmahendrakar.metadatawiper.metadata.MetadataItem
import com.prateekmahendrakar.metadatawiper.metadata.MetadataLabel
import com.prateekmahendrakar.metadatawiper.metadata.MetadataWarning
import com.prateekmahendrakar.metadatawiper.metadata.MetadataWarningKind
import com.prateekmahendrakar.metadatawiper.metadata.StripOptions
import com.prateekmahendrakar.metadatawiper.metadata.io.BinaryReader
import com.prateekmahendrakar.metadatawiper.metadata.io.BlankedRange
import com.prateekmahendrakar.metadatawiper.metadata.io.FileSpan
import com.prateekmahendrakar.metadatawiper.metadata.riff.RiffChunk
import com.prateekmahendrakar.metadatawiper.metadata.riff.RiffChunkReader
import com.prateekmahendrakar.metadatawiper.metadata.riff.RiffInfoList
import java.nio.ByteBuffer
import java.nio.ByteOrder

/*
 * Works out what an AVI holds and which bytes a strip overwrites. Nothing moves, because `idx1`
 * offsets are relative to `movi` and OpenDML index offsets are absolute: a metadata chunk is
 * renamed `JUNK` with its size unchanged and its data zeroed, which every player skips. The one
 * exception is data after the last RIFF, which is cut off.
 *
 * Header lists have allowlists, and everything else in them is blanked. `movi` and `idx1` are
 * kept, because that's where the media and its index live; only SEI user data inside H.264 and
 * HEVC frames is overwritten there (see AviVideoScanner).
 *
 * Song and movie info is the one kind of metadata [options] can keep: the first top-level
 * `LIST INFO` is rebuilt in place with only its title, artist, album, genre and track (see
 * RiffInfoList). Whether it can be kept decides how it's reported, so that's worked out whatever
 * the options say; they only decide whether it is.
 */
class AviStripPlanner(private val reader: BinaryReader,
                      private val options: StripOptions = StripOptions()) {

    // region State

    private val riff = RiffChunkReader(reader)
    private val infoList = RiffInfoList(reader, riff)
    private val video = AviVideoScanner(reader, riff)

    private val items = mutableListOf<MetadataItem>()
    private val warnings = linkedSetOf<MetadataWarning>()
    private val blanked = mutableListOf<BlankedRange>()
    private val unknownChunks = linkedSetOf<String>()
    private var outputLength = reader.size
    private var mediaInfoList: RiffChunk? = null

    private val dates = MetadataCategory.DateTime
    private val other = MetadataCategory.Other

    private val keptStreamChunks = setOf(STRH, STRF, "indx", "vprp")

    // Camera vendor lists: Nikon, Pentax (two), Canon, and the `exif` list some cameras write with make, model and date.
    private val vendorLists = setOf("ncdt", "hydt", "pntx", "CNTH", "exif")

    // `strd` is codec data, but some cameras put an EXIF block (`AVIF`), Casio data or a vendor name there instead.
    private val vendorStreamData = setOf("AVIF", "CASI", "Zora")

    private companion object {
        const val AVI = "AVI "
        const val AVIX = "AVIX"
        const val HDRL = "hdrl"
        const val STRL = "strl"
        const val ODML = "odml"
        const val MOVI = "movi"
        const val INFO = "INFO"
        const val JUNK = "JUNK"
        const val AVIH = "avih"
        const val STRH = "strh"
        const val STRF = "strf"
        const val STRD = "strd"
        const val STRN = "strn"
        const val DMLH = "dmlh"
        const val IDX1 = "idx1"
        const val IDIT = "IDIT"
        const val ISMP = "ISMP"
        const val XMP = "_PMX"
        const val SUBTITLE_STREAM_TYPE = "txts"

        // Display only: a longer text chunk is still blanked whole.
        const val MAX_TEXT_SIZE = 1024

        // Muxers reserve JUNK for an OpenDML index or header written later; empty, it holds these 12 bytes and zeros.
        const val PLACEHOLDER_HEADER_SIZE = 12
        private val EMPTY_INDEX_PREFIX = byteArrayOf(4, 0, 0, 0, 0, 0, 0, 0)
        private val EMPTY_ODML_PREFIX = "odmldmlh".toByteArray(Charsets.US_ASCII)
    }

    // endregion State

    // region Methods

    fun plan(): AviStripPlan {
        val forms = mutableListOf(riff.readForm(0, AVI))
        while (riff.hasForm(forms.last().end, AVIX)) {
            forms += riff.readForm(forms.last().end, AVIX)
        }

        val firstChunks = riff.children(forms.first())
        val headers = firstChunks.firstOrNull { riff.isList(it, HDRL) } ?: throw MalformedFileException("AVI has no header list")
        if (firstChunks.none { riff.isList(it, MOVI) }) {
            throw MalformedFileException("AVI has no movie data list")
        }
        mediaInfoList = firstChunks.firstOrNull { riff.isList(it, INFO) }
        planHeaders(headers)
        for (form in forms) {
            planForm(form, headers)
        }
        items += video.items()
        warnings += video.warnings
        if (unknownChunks.isNotEmpty()) {
            warnings += MetadataWarning(MetadataWarningKind.UnknownElementsKept, unknownChunks.toList())
        }
        planTrailing(forms.last().end)

        val changed = (blanked.filter { it.isAlreadyBlank(reader) == false } + video.blanked).sortedBy { it.span.start }
        return AviStripPlan(items, warnings.toList(), changed, outputLength)
    }

    private fun planForm(form: RiffChunk,
                         headers: RiffChunk) {
        for (chunk in riff.children(form)) {
            when {
                chunk == headers || chunk.fourCc == IDX1 -> Unit
                riff.isList(chunk, MOVI) -> planMovie(chunk)
                else -> planOther(chunk)
            }
        }
    }

    // Muxers pad between frames, and cameras reuse the padding. Anything else there might be a frame, so it's only reported.
    private fun planMovie(movie: RiffChunk) {
        val isWhole = video.scan(movie) { if (it.fourCc == JUNK) planJunk(it) else unknownChunks += it.fourCc.trim() }
        if (isWhole == false && video.warnings.isEmpty()) {
            unknownChunks += MOVI
        }
    }

    // region Header lists

    private fun planHeaders(headers: RiffChunk) {
        val children = riff.children(headers)
        if (children.firstOrNull()?.fourCc != AVIH) {
            throw MalformedFileException("AVI header list doesn't start with a main header")
        }
        for (child in children) {
            when {
                child.fourCc == AVIH -> Unit
                riff.isList(child, STRL) -> planStream(child)
                riff.isList(child, ODML) -> planOpenDml(child)
                else -> planOther(child)
            }
        }
    }

    private fun planStream(stream: RiffChunk) {
        val children = riff.children(stream)
        val streamType = children.firstOrNull { it.fourCc == STRH }?.let { streamType(it) } ?: ""
        if (streamType == SUBTITLE_STREAM_TYPE) {
            warnings += MetadataWarning(MetadataWarningKind.SubtitleTracksKept)
        }
        video.addStream(streamType, children.firstOrNull { it.fourCc == STRF })
        for (child in children) {
            when (child.fourCc) {
                in keptStreamChunks -> Unit
                STRD -> planStreamData(child)
                STRN -> blank(child, other, MetadataLabel.TRACK_NAME, text(child))
                else -> planOther(child)
            }
        }
    }

    private fun streamType(header: RiffChunk): String {
        return if (header.dataLength < RiffChunkReader.FOURCC_SIZE) "" else fourCcAt(header.dataStart)
    }

    private fun planStreamData(data: RiffChunk) {
        if (data.dataLength < RiffChunkReader.FOURCC_SIZE) {
            return
        }
        val signature = fourCcAt(data.dataStart)
        if (signature in vendorStreamData) {
            blank(data, MetadataCategory.Device, MetadataLabel.VENDOR_DATA, signature.trim())
        } else if (BlankedRange(FileSpan(data.dataStart, data.end)).isAlreadyBlank(reader) == false) {
            unknownChunks += STRD
        }
    }

    private fun planOpenDml(openDml: RiffChunk) {
        for (child in riff.children(openDml)) {
            when (child.fourCc) {
                DMLH -> Unit
                else -> planOther(child)
            }
        }
    }

    // endregion Header lists

    // region Other chunks

    // Anything outside the allowlists, at the top level or in a header list.
    private fun planOther(chunk: RiffChunk) {
        when (chunk.fourCc) {
            JUNK -> planJunk(chunk)
            IDIT -> blank(chunk, dates, MetadataLabel.CREATION_TIME, text(chunk))
            ISMP -> blank(chunk, dates, MetadataLabel.TIMECODE, text(chunk))
            XMP -> blank(chunk, other, MetadataLabel.XMP)
            RiffChunkReader.LIST -> planList(chunk)
            else -> blank(chunk, other, MetadataLabel.UNKNOWN_CHUNK, chunk.fourCc.trim())
        }
    }

    private fun planList(list: RiffChunk) {
        when (val listType = riff.listType(list)) {
            INFO -> planInfo(list)
            in vendorLists -> blank(list, MetadataCategory.Device, MetadataLabel.VENDOR_DATA, listType.trim())
            else -> blank(list, other, MetadataLabel.UNKNOWN_CHUNK, listType.trim())
        }
    }

    // Only the first top-level list keeps its song info; a muxer writes one there, and any other is more likely left over.
    private fun planInfo(info: RiffChunk) {
        val rebuilt = if (info == mediaInfoList) infoList.rebuild(info) else null
        val found = infoList.read(info, keepsMediaInfo = rebuilt != null)
        if (rebuilt != null && options.keepMediaInfo) {
            items += found
            blanked += rebuilt
        } else {
            blank(info, found)
        }
    }

    // Some cameras put data in JUNK, so it's zeroed unless it's only an empty placeholder.
    private fun planJunk(junk: RiffChunk) {
        if (isEmptyPlaceholder(junk)) {
            return
        }
        val range = BlankedRange(FileSpan(junk.dataStart, junk.end))
        if (range.isAlreadyBlank(reader) == false) {
            items += MetadataItem(other, MetadataLabel.LEFTOVER_DATA, byteSize = junk.dataLength)
        }
        blanked += range
    }

    private fun isEmptyPlaceholder(junk: RiffChunk): Boolean {
        if (junk.dataLength < PLACEHOLDER_HEADER_SIZE) {
            return false
        }
        reader.seek(junk.dataStart)
        val header = reader.readBytes(PLACEHOLDER_HEADER_SIZE)
        val prefix = header.copyOf(EMPTY_INDEX_PREFIX.size)
        return (prefix.contentEquals(EMPTY_INDEX_PREFIX) || prefix.contentEquals(EMPTY_ODML_PREFIX)) &&
               BlankedRange(FileSpan(junk.dataStart + PLACEHOLDER_HEADER_SIZE, junk.end)).isAlreadyBlank(reader)
    }

    // A second RIFF of another type is still data after the movie, so it's cut off with the rest.
    private fun planTrailing(lastFormEnd: Long) {
        if (lastFormEnd == reader.size) {
            return
        }
        val trailing = FileSpan(lastFormEnd, reader.size)
        if (BlankedRange(trailing).isAlreadyBlank(reader) == false) {
            items += MetadataItem(MetadataCategory.EmbeddedMedia, MetadataLabel.EMBEDDED_DATA, byteSize = trailing.length)
        }
        outputLength = lastFormEnd
    }

    // endregion Other chunks

    // region Blanking

    private fun blank(chunk: RiffChunk,
                      category: MetadataCategory,
                      label: String,
                      detail: String = "") {
        blank(chunk, listOf(MetadataItem(category, label, detail, chunk.dataLength)))
    }

    // The chunk keeps its size and its pad byte, so everything after it stays where it was.
    private fun blank(chunk: RiffChunk,
                      found: List<MetadataItem>) {
        items += found
        val header = ByteBuffer.allocate(RiffChunkReader.CHUNK_HEADER_SIZE.toInt())
                               .order(ByteOrder.LITTLE_ENDIAN)
                               .put(JUNK.toByteArray(Charsets.US_ASCII))
                               .putInt(chunk.dataLength.toInt())
                               .array()
        blanked += BlankedRange(FileSpan(chunk.start, chunk.end), header)
    }

    private fun text(chunk: RiffChunk): String {
        reader.seek(chunk.dataStart)
        val bytes = reader.readBytes(minOf(chunk.dataLength, MAX_TEXT_SIZE.toLong()).toInt())
        val length = bytes.indexOf(0).let { if (it == -1) bytes.size else it }
        return String(bytes, 0, length, Charsets.UTF_8).trim()
    }

    private fun fourCcAt(position: Long): String {
        reader.seek(position)
        return reader.readAscii(RiffChunkReader.FOURCC_SIZE)
    }

    // endregion Blanking

    // endregion Methods
}
