package com.prateekmahendrakar.metadatawiper.metadata.wav

import com.prateekmahendrakar.metadatawiper.metadata.MalformedFileException
import com.prateekmahendrakar.metadatawiper.metadata.MetadataCategory
import com.prateekmahendrakar.metadatawiper.metadata.MetadataItem
import com.prateekmahendrakar.metadatawiper.metadata.MetadataLabel
import com.prateekmahendrakar.metadatawiper.metadata.MetadataWarning
import com.prateekmahendrakar.metadatawiper.metadata.MetadataWarningKind
import com.prateekmahendrakar.metadatawiper.metadata.StripOptions
import com.prateekmahendrakar.metadatawiper.metadata.audiotag.AudioTagPlanner
import com.prateekmahendrakar.metadatawiper.metadata.audiotag.Id3v2Reader
import com.prateekmahendrakar.metadatawiper.metadata.audiotag.TrailingTagReader
import com.prateekmahendrakar.metadatawiper.metadata.io.BinaryReader
import com.prateekmahendrakar.metadatawiper.metadata.io.BlankedRange
import com.prateekmahendrakar.metadatawiper.metadata.io.ChannelSlice
import com.prateekmahendrakar.metadatawiper.metadata.io.FileSpan
import com.prateekmahendrakar.metadatawiper.metadata.io.Splice
import com.prateekmahendrakar.metadatawiper.metadata.io.SplicedCopy
import com.prateekmahendrakar.metadatawiper.metadata.riff.RiffChunk
import com.prateekmahendrakar.metadatawiper.metadata.riff.RiffChunkReader
import com.prateekmahendrakar.metadatawiper.metadata.riff.RiffInfoList
import java.nio.ByteBuffer
import java.nio.ByteOrder
import java.nio.channels.SeekableByteChannel

/*
 * Works out what a WAV, RF64 or BW64 file holds and what a strip cuts. Cue points and loop
 * points count samples and `ds64` holds sizes, not offsets, so metadata chunks are cut rather
 * than blanked, and the RIFF size is rewritten to match. The format, the audio and the chunks
 * that describe how to play it are kept; everything else is cut, and so is anything after the
 * RIFF. With StripOptions.keepMediaInfo the first `LIST INFO` keeps its title, artist, album,
 * genre and track, and the first `id3 ` chunk is rewritten with only its song info.
 */
class WavStripPlanner(private val input: SeekableByteChannel,
                      private val options: StripOptions) {

    // region State

    private val reader = BinaryReader(input)
    private val riff = RiffChunkReader(reader)
    private val infoList = RiffInfoList(reader, riff)

    private val items = mutableListOf<MetadataItem>()
    private val warnings = linkedSetOf<MetadataWarning>()
    private val splices = mutableListOf<Splice>()
    private var hasInfo = false
    private var hasId3 = false

    // `PEAK` and `levl` are peak levels and `chna` is spatial audio channel assignments; `cue `, `smpl` and `inst` are playback points.
    private val keptChunks = setOf("fmt ", "fact", "data", "ds64", "cue ", "inst", "chna")
    private val paddingChunks = setOf("JUNK", "junk", "PAD ", "FLLR")
    private val id3Chunks = setOf("id3 ", "ID3 ")

    private companion object {
        const val FMT = "fmt "
        const val DATA = "data"
        const val BEXT = "bext"
        const val INFO = "INFO"
        const val CUE_LABELS = "adtl"
        const val XMP = "_PMX"
        const val UMID = "umid"
        const val CART = "cart"
        const val DISP = "DISP"
        const val PEAK = "PEAK"
        const val LEVELS = "levl"
        const val SAMPLER = "smpl"

        // Where these chunks say when they were made: seconds since 1970, and text followed by reserved bytes.
        private val peakTime = 4L..<8L
        private val levelsTime = 32L..<120L

        // The sampler's maker and model, then its loops after the fixed fields, then data of its own.
        private val samplerName = 0L..<8L
        const val SAMPLER_LOOP_COUNT_OFFSET = 28L
        const val SAMPLER_FIXED_SIZE = 36L
        const val SAMPLER_LOOP_SIZE = 24L
        private val xmlChunks = setOf("iXML", "axml")

        // A bext chunk is 602 bytes plus its coding history, which can be long; the report needs only the start of it.
        const val MAX_BEXT_READ = 4096
    }

    // endregion State

    // region Methods

    fun plan(): WavStripPlan {
        val layout = WavChunkReader(reader).read()
        if (layout.chunks.none { it.fourCc == FMT }) {
            throw MalformedFileException("WAV has no format chunk")
        }
        if (layout.chunks.none { it.fourCc == DATA }) {
            throw MalformedFileException("WAV has no audio data")
        }
        for (chunk in layout.chunks) {
            planChunk(chunk)
        }
        layout.strayBytes?.let { planPadding(it) }
        planAfterRiff(layout.end)

        val sorted = splices.sortedBy { it.span.start }
        val sizeSplice = layout.riffSizeField?.let { riffSizeSplice(it, SplicedCopy.outputLength(reader.size, sorted)) }
        val all = if (sizeSplice == null) sorted else (sorted + sizeSplice).sortedBy { it.span.start }
        return WavStripPlan(items, warnings.toList(), all)
    }

    private fun planChunk(chunk: RiffChunk) {
        when (chunk.fourCc) {
            in keptChunks -> Unit
            PEAK -> zero(chunk, MetadataCategory.DateTime, MetadataLabel.TIMESTAMP, peakTime)
            LEVELS -> zero(chunk, MetadataCategory.DateTime, MetadataLabel.TIMESTAMP, levelsTime)
            SAMPLER -> zero(chunk, MetadataCategory.Device, MetadataLabel.VENDOR_DATA, samplerName, samplerData(chunk)..<chunk.dataLength)
            BEXT -> cut(chunk, BroadcastExtensionReader.items(readData(chunk, MAX_BEXT_READ), chunk.dataLength))
            RiffChunkReader.LIST -> planList(chunk)
            in id3Chunks -> planId3(chunk)
            in xmlChunks -> cut(chunk, MetadataItem(MetadataCategory.Other, MetadataLabel.XML_METADATA, chunk.fourCc, chunk.dataLength))
            XMP -> cut(chunk, MetadataItem(MetadataCategory.Other, MetadataLabel.XMP, byteSize = chunk.dataLength))
            UMID -> cut(chunk, MetadataItem(MetadataCategory.Device, MetadataLabel.UMID, byteSize = chunk.dataLength))
            CART -> cut(chunk, MetadataItem(MetadataCategory.Other, MetadataLabel.TAGS, CART, chunk.dataLength))
            DISP -> cut(chunk, MetadataItem(MetadataCategory.EmbeddedMedia, MetadataLabel.EMBEDDED_DATA, DISP, chunk.dataLength))
            in paddingChunks -> planPadding(FileSpan(chunk.start, chunk.end), FileSpan(chunk.dataStart, chunk.end))
            else -> cut(chunk, MetadataItem(MetadataCategory.Other, MetadataLabel.UNKNOWN_CHUNK, chunk.fourCc.trim(), chunk.dataLength))
        }
    }

    private fun samplerData(sampler: RiffChunk): Long {
        if (sampler.dataLength < SAMPLER_FIXED_SIZE) {
            return sampler.dataLength
        }
        reader.seek(sampler.dataStart + SAMPLER_LOOP_COUNT_OFFSET)
        return minOf(SAMPLER_FIXED_SIZE + reader.readU32() * SAMPLER_LOOP_SIZE, sampler.dataLength)
    }

    // Zeroes parts of a chunk that's kept, given as offsets into its data.
    private fun zero(chunk: RiffChunk,
                     category: MetadataCategory,
                     label: String,
                     vararg parts: LongRange) {
        val found = parts.map { FileSpan(chunk.dataStart + it.first, chunk.dataStart + minOf(it.last + 1, chunk.dataLength)) }
                         .filter { it.length > 0 && BlankedRange(it).isAlreadyBlank(reader) == false }
        if (found.isNotEmpty()) {
            items += MetadataItem(category, label, byteSize = found.sumOf { it.length })
            splices += found.map { Splice(it, ByteArray(it.length.toInt())) }
        }
    }

    private fun planList(list: RiffChunk) {
        val listType = if (list.dataLength >= RiffChunkReader.FOURCC_SIZE) riff.listType(list) else ""
        when (listType) {
            INFO -> planInfo(list)
            CUE_LABELS -> cut(list, MetadataItem(MetadataCategory.Other, MetadataLabel.CUE_LABELS, byteSize = list.dataLength))
            else -> cut(list, MetadataItem(MetadataCategory.Other, MetadataLabel.UNKNOWN_CHUNK, listType.trim(), list.dataLength))
        }
    }

    // Only the first list keeps its song info; a second is more likely left over from an earlier edit.
    private fun planInfo(info: RiffChunk) {
        val rewritten = if (hasInfo) null else infoList.rewrite(info)
        hasInfo = true
        items += infoList.read(info, keepsMediaInfo = rewritten != null)
        splices += Splice(FileSpan(info.start, info.end), if (options.keepMediaInfo && rewritten != null) rewritten else ByteArray(0))
    }

    // An ID3 tag in a chunk of its own, as taggers add to WAV. Its first tag can keep its song info, as at the start of an MP3.
    private fun planId3(chunk: RiffChunk) {
        val keepsTags = hasId3 == false
        hasId3 = true
        val slice = ChannelSlice(input, FileSpan(chunk.dataStart, chunk.dataStart + chunk.dataLength))
        val spans = try {
            Id3v2Reader(slice).leadingTagSpans()
        } catch (_: MalformedFileException) {
            emptyList()
        }
        if (spans.isEmpty()) {
            warnings += MetadataWarning(MetadataWarningKind.DamagedTag)
            cut(chunk, MetadataItem(MetadataCategory.Other, MetadataLabel.TAGS, "ID3v2", chunk.dataLength))
            return
        }

        val tags = AudioTagPlanner(slice).plan(spans, emptyList(), options, keepsTags)
        items += tags.items
        warnings += tags.warnings
        val kept = tags.splices.first().replacement
        splices += Splice(FileSpan(chunk.start, chunk.end), if (kept.isEmpty()) ByteArray(0) else chunkBytes(chunk.fourCc, kept))
    }

    // Writers pad with zeros; anything else in padding is left over from earlier data, so it's reported. It's cut either way.
    private fun planPadding(span: FileSpan,
                            contents: FileSpan = span) {
        if (BlankedRange(contents).isAlreadyBlank(reader) == false) {
            items += MetadataItem(MetadataCategory.Other, MetadataLabel.LEFTOVER_DATA, byteSize = contents.length)
        }
        splices += Splice(span)
    }

    // Taggers append ID3v1 and APE tags to WAV files as they do to MP3. Whatever follows the RIFF is cut.
    private fun planAfterRiff(end: Long) {
        if (end == reader.size) {
            return
        }
        val trailing = TrailingTagReader(input).read(end)
        val tags = AudioTagPlanner(input).plan(emptyList(), trailing, options, keepsTags = false)
        items += tags.items
        warnings += tags.warnings

        val other = FileSpan(end, trailing.minOfOrNull { it.span.start } ?: reader.size)
        if (other.length > 0 && BlankedRange(other).isAlreadyBlank(reader) == false) {
            items += MetadataItem(MetadataCategory.EmbeddedMedia, MetadataLabel.AFTER_AUDIO, byteSize = other.length)
        }
        splices += Splice(FileSpan(end, reader.size))
    }

    private fun cut(chunk: RiffChunk,
                    found: MetadataItem) = cut(chunk, listOf(found))

    private fun cut(chunk: RiffChunk,
                    found: List<MetadataItem>) {
        items += found
        splices += Splice(FileSpan(chunk.start, chunk.end))
    }

    // The new RIFF size in the header, or in `ds64` for RF64, whose field is 8 bytes wide.
    private fun riffSizeSplice(field: FileSpan,
                               outputLength: Long): Splice {
        val riffSize = outputLength - RiffChunkReader.CHUNK_HEADER_SIZE
        val bytes = ByteBuffer.allocate(field.length.toInt()).order(ByteOrder.LITTLE_ENDIAN)
        if (field.length == Long.SIZE_BYTES.toLong()) {
            bytes.putLong(riffSize)
        } else {
            bytes.putInt(minOf(riffSize, 0xFFFFFFFFL).toInt())
        }
        return Splice(field, bytes.array())
    }

    private fun chunkBytes(fourCc: String,
                           data: ByteArray): ByteArray {
        val header = ByteBuffer.allocate(RiffChunkReader.CHUNK_HEADER_SIZE.toInt())
                               .order(ByteOrder.LITTLE_ENDIAN)
                               .put(fourCc.toByteArray(Charsets.US_ASCII))
                               .putInt(data.size)
                               .array()
        return header + data + ByteArray(data.size and 1)
    }

    private fun readData(chunk: RiffChunk,
                         maxLength: Int): ByteArray {
        reader.seek(chunk.dataStart)
        return reader.readBytes(minOf(chunk.dataLength, maxLength.toLong()).toInt())
    }

    // endregion Methods
}
