package com.prateekmahendrakar.metadatawiper.metadata

import com.prateekmahendrakar.metadatawiper.metadata.audiotag.Id3v2Reader
import com.prateekmahendrakar.metadatawiper.metadata.io.ByteArrayChannel
import com.prateekmahendrakar.metadatawiper.metadata.mpegaudio.AdtsFrameHeader
import com.prateekmahendrakar.metadatawiper.metadata.mpegaudio.MpegAudioFrameHeader
import java.nio.ByteBuffer
import java.nio.ByteOrder
import java.nio.channels.SeekableByteChannel

object FormatDetector {

    // region State

    /*
     * Most signatures fit in the first few bytes, and an ISO BMFF `ftyp` brand list in the first
     * 64. MPEG transport streams are the outlier: they're recognised by the 0x47 sync byte
     * repeating every 188 bytes (192 for M2TS), which takes 389 bytes to see three times.
     */
    const val HEADER_SIZE = 512

    // Readers accept junk before `%PDF-`, so detection looks that far for it.
    const val PDF_SEARCH_SIZE = 1024

    private val jpegSignature = byteArrayOf(0xFF.toByte(), 0xD8.toByte(), 0xFF.toByte())
    private val pngSignature = byteArrayOf(0x89.toByte(), 0x50, 0x4E, 0x47, 0x0D, 0x0A, 0x1A, 0x0A)
    private val gif87Signature = ascii("GIF87a")
    private val gif89Signature = ascii("GIF89a")
    private val riffSignature = ascii("RIFF")
    private val webPSignature = ascii("WEBP")
    private val aviSignature = ascii("AVI ")
    private val waveSignature = ascii("WAVE")
    private val rf64Signature = ascii("RF64")
    private val bw64Signature = ascii("BW64")
    private val rf64SizePlaceholder = byteArrayOf(-1, -1, -1, -1)
    private val flacSignature = ascii("fLaC")
    private val oggSignature = ascii("OggS")
    private val opusIdentification = ascii("OpusHead")

    // The multichannel variants map to the same formats; their handler refuses them with the reason.
    private val amrSignatures = listOf(ascii("#!AMR\n") to FileFormat.Amr,
                                       ascii("#!AMR_MC1.0\n") to FileFormat.Amr,
                                       ascii("#!AMR-WB\n") to FileFormat.AmrWb,
                                       ascii("#!AMR-WB_MC1.0\n") to FileFormat.AmrWb)
    private val ftypSignature = ascii("ftyp")
    private val bmpSignature = ascii("BM")
    private val tiffLittleEndianSignature = byteArrayOf(0x49, 0x49, 0x2A, 0x00)
    private val tiffBigEndianSignature = byteArrayOf(0x4D, 0x4D, 0x00, 0x2A)
    private val ebmlSignature = byteArrayOf(0x1A, 0x45, 0xDF.toByte(), 0xA3.toByte())
    private val mpegPsSignature = byteArrayOf(0x00, 0x00, 0x01, 0xBA.toByte())
    private val pdfSignature = ascii("%PDF-")

    private val avifBrands = setOf("avif", "avis")
    private val heifBrands = setOf("heic", "heix", "hevc", "hevx", "heim", "heis", "mif1", "msf1")
    private val mp4Brands = setOf("isom", "iso2", "iso3", "iso4", "iso5", "iso6", "iso7", "iso8", "iso9",
                                  "mp41", "mp42", "mp71", "avc1", "dash", "M4V ", "M4VH", "M4VP",
                                  "mmp4", "XAVC", "MSNV", "f4v ")
    private const val QUICKTIME_BRAND = "qt  "
    private val threeGppBrandPrefixes = listOf("3gp", "3g2")

    // Only the major brand counts: an M4V lists `M4A ` among its compatible brands.
    private val m4aMajorBrands = setOf("M4A ", "M4B ", "M4P ", "F4A ", "F4B ")

    // Canon's CR3 raw format shares the container; it mustn't pass as video.
    private val excludedMajorBrands = setOf("crx ")

    // QuickTime files that predate `ftyp` start straight with one of these.
    private val quickTimeLeadingBoxes = setOf("moov", "mdat", "wide", "free", "skip", "pnot")

    // Header sizes of BITMAPCOREHEADER, BITMAPINFOHEADER and its V2–V5 successors.
    private val bmpInfoHeaderSizes = setOf(12L, 40L, 52L, 56L, 108L, 124L)

    private const val RIFF_FORM_OFFSET = 8
    private const val FTYP_OFFSET = 4
    private const val FIRST_BRAND_OFFSET = 8
    private const val COMPATIBLE_BRANDS_OFFSET = 16
    private const val BRAND_SIZE = 4
    private const val BOX_HEADER_SIZE = 8L
    private const val LARGE_BOX_SIZE = 1L
    private const val BMP_INFO_HEADER_SIZE_OFFSET = 14

    private const val EBML_DOC_TYPE_ID = 0x4282L
    private const val MATROSKA_DOC_TYPE = "matroska"
    private const val WEBM_DOC_TYPE = "webm"

    private const val TS_SYNC_BYTE: Byte = 0x47
    private const val TS_PACKET_SIZE = 188
    private const val M2TS_PACKET_SIZE = 192
    private const val M2TS_SYNC_OFFSET = 4
    private const val TS_SYNC_COUNT = 3

    private const val OGG_VERSION_OFFSET = 4
    private const val OGG_HEADER_TYPE_OFFSET = 5
    private const val OGG_SEGMENT_COUNT_OFFSET = 26
    private const val OGG_PAGE_HEADER_SIZE = 27
    private const val OGG_BEGINNING_OF_STREAM = 0x02
    private const val RF64_SIZE_OFFSET = 4

    // endregion State

    // region Methods

    // The signature table over bytes already read; a leading ID3v2 tag or a second frame header only counts if it fits.
    fun detect(header: ByteArray): FileFormat = detect(ByteArrayChannel(header))

    /*
     * Reads what it needs from [input], which a 512-byte header can't always cover: an ID3v2
     * tag with cover art runs to megabytes before the audio, and an MPEG audio frame header
     * only counts when another one follows at the frame length. The channel's position is
     * left wherever detection stopped.
     */
    fun detect(input: SeekableByteChannel): FileFormat {
        val signatureFormat = detectSignature(readAt(input, 0, HEADER_SIZE))
        if (signatureFormat != FileFormat.Unknown) {
            return signatureFormat
        }
        if (findPdfHeader(input) >= 0) {
            return FileFormat.Pdf
        }
        return detectFrameSync(input, 0) ?: detectAfterId3(input)
    }

    // The offset of `%PDF-` in the first PDF_SEARCH_SIZE bytes, or -1. PDF offsets count from there.
    fun findPdfHeader(input: SeekableByteChannel): Long {
        val start = readAt(input, 0, PDF_SEARCH_SIZE)
        for (offset in 0..start.size - pdfSignature.size) {
            if (start.hasSignature(pdfSignature, offset)) {
                return offset.toLong()
            }
        }
        return -1
    }

    // ID3v2 is only written in front of MP3 and ADTS, and taggers add it to FLAC; anything else behind one is unknown.
    private fun detectAfterId3(input: SeekableByteChannel): FileFormat {
        val tags = try {
            Id3v2Reader(input).leadingTagSpans()
        } catch (_: MalformedFileException) {
            return FileFormat.Unknown
        }
        val audioStart = tags.lastOrNull()?.end ?: return FileFormat.Unknown
        if (readAt(input, audioStart, flacSignature.size).hasSignature(flacSignature)) {
            return FileFormat.Flac
        }
        return detectFrameSync(input, audioStart) ?: FileFormat.Unknown
    }

    // MP3 and ADTS have no magic number, so a frame header only counts when the next frame starts with one too.
    private fun detectFrameSync(input: SeekableByteChannel,
                                position: Long): FileFormat? {
        val first = readAt(input, position, AdtsFrameHeader.SIZE)
        val mpegHeader = MpegAudioFrameHeader.parse(first)
        if (mpegHeader != null) {
            val next = MpegAudioFrameHeader.parse(readAt(input, position + mpegHeader.frameLength, MpegAudioFrameHeader.SIZE))
            return if (next != null && mpegHeader.belongsToSameStream(next)) FileFormat.Mp3 else null
        }
        val adtsHeader = AdtsFrameHeader.parse(first) ?: return null
        val next = AdtsFrameHeader.parse(readAt(input, position + adtsHeader.frameLength, AdtsFrameHeader.SIZE))
        return if (next != null && adtsHeader.belongsToSameStream(next)) FileFormat.Aac else null
    }

    private fun detectSignature(header: ByteArray): FileFormat {
        if (header.hasSignature(jpegSignature)) {
            return FileFormat.Jpeg
        }
        if (header.hasSignature(pngSignature)) {
            return FileFormat.Png
        }
        if (header.hasSignature(gif87Signature) || header.hasSignature(gif89Signature)) {
            return FileFormat.Gif
        }
        if (header.hasSignature(riffSignature) && header.hasSignature(webPSignature, RIFF_FORM_OFFSET)) {
            return FileFormat.WebP
        }
        if (header.hasSignature(riffSignature) && header.hasSignature(aviSignature, RIFF_FORM_OFFSET)) {
            return FileFormat.Avi
        }
        if (isWave(header)) {
            return FileFormat.Wav
        }
        if (header.hasSignature(flacSignature)) {
            return FileFormat.Flac
        }
        if (header.hasSignature(oggSignature)) {
            return detectOgg(header)
        }
        amrSignatures.firstOrNull { header.hasSignature(it.first) }?.let { return it.second }
        if (header.hasSignature(ftypSignature, FTYP_OFFSET)) {
            return detectIsoBmff(header)
        }
        if (hasLeadingQuickTimeBox(header)) {
            return FileFormat.QuickTime
        }
        if (header.hasSignature(ebmlSignature)) {
            return detectMatroska(header)
        }
        if (header.hasSignature(bmpSignature) && hasBmpInfoHeader(header)) {
            return FileFormat.Bmp
        }
        if (header.hasSignature(tiffLittleEndianSignature) || header.hasSignature(tiffBigEndianSignature)) {
            return FileFormat.Tiff
        }
        if (header.hasSignature(mpegPsSignature)) {
            return FileFormat.MpegPs
        }
        if (hasTsSync(header, 0, TS_PACKET_SIZE) || hasTsSync(header, M2TS_SYNC_OFFSET, M2TS_PACKET_SIZE)) {
            return FileFormat.MpegTs
        }
        return FileFormat.Unknown
    }

    // HEIF, AVIF, MP4, MOV and 3GP all share the `ftyp` signature, so the brands decide.
    private fun detectIsoBmff(header: ByteArray): FileFormat {
        val brands = readBrands(header)
        if (brands.any { it in avifBrands }) {
            return FileFormat.Avif
        }
        if (brands.any { it in heifBrands }) {
            return FileFormat.Heif
        }

        val majorBrand = brands.firstOrNull() ?: return FileFormat.Unknown
        if (majorBrand in excludedMajorBrands) {
            return FileFormat.Unknown
        }
        if (majorBrand in m4aMajorBrands) {
            return FileFormat.M4a
        }
        if (majorBrand == QUICKTIME_BRAND) {
            return FileFormat.QuickTime
        }
        if (threeGppBrandPrefixes.any { majorBrand.startsWith(it) }) {
            return FileFormat.ThreeGpp
        }
        if (brands.any { it in mp4Brands }) {
            return FileFormat.Mp4
        }
        if (QUICKTIME_BRAND in brands) {
            return FileFormat.QuickTime
        }
        return FileFormat.Unknown
    }

    // The major brand, then the compatible brands, skipping the minor version between them.
    private fun readBrands(header: ByteArray): List<String> {
        val boxSize = readUInt32(header, 0, ByteOrder.BIG_ENDIAN)
        val brandsEnd = minOf(boxSize, header.size.toLong()).toInt()
        val brandOffsets = listOf(FIRST_BRAND_OFFSET) + (COMPATIBLE_BRANDS_OFFSET until brandsEnd step BRAND_SIZE)
        return brandOffsets.filter { it + BRAND_SIZE <= brandsEnd }
                           .map { String(header, it, BRAND_SIZE, Charsets.ISO_8859_1) }
    }

    // RF64 and BW64 put 0xFFFFFFFF in the RIFF size and the real sizes in a `ds64` chunk.
    private fun isWave(header: ByteArray): Boolean {
        if (header.hasSignature(waveSignature, RIFF_FORM_OFFSET) == false) {
            return false
        }
        if (header.hasSignature(riffSignature)) {
            return true
        }
        val isRf64 = header.hasSignature(rf64Signature) || header.hasSignature(bw64Signature)
        return isRf64 && header.hasSignature(rf64SizePlaceholder, RF64_SIZE_OFFSET)
    }

    /*
     * The first page of a stream has the beginning-of-stream flag and holds only the codec's
     * identification packet. Anything but Vorbis or Opus (FLAC, Speex, Theora, Skeleton) still
     * detects as Ogg, so the handler can say why it's refused.
     */
    private fun detectOgg(header: ByteArray): FileFormat {
        if (header.size < OGG_PAGE_HEADER_SIZE || header[OGG_VERSION_OFFSET] != 0.toByte()) {
            return FileFormat.Unknown
        }
        if (header[OGG_HEADER_TYPE_OFFSET].toInt() and OGG_BEGINNING_OF_STREAM == 0) {
            return FileFormat.Unknown
        }
        val packetStart = OGG_PAGE_HEADER_SIZE + (header[OGG_SEGMENT_COUNT_OFFSET].toInt() and 0xFF)
        if (header.hasSignature(opusIdentification, packetStart)) {
            return FileFormat.Opus
        }
        return FileFormat.Ogg
    }

    private fun hasLeadingQuickTimeBox(header: ByteArray): Boolean {
        if (header.size < BOX_HEADER_SIZE) {
            return false
        }
        val size = readUInt32(header, 0, ByteOrder.BIG_ENDIAN)
        val type = String(header, FTYP_OFFSET, BRAND_SIZE, Charsets.ISO_8859_1)
        return type in quickTimeLeadingBoxes && (size >= BOX_HEADER_SIZE || size == LARGE_BOX_SIZE)
    }

    /*
     * The EBML header's DocType names the flavour. It's a short master element right at the
     * start, so the whole header fits in what we read; if DocType isn't there, the file isn't
     * one we recognise.
     */
    private fun detectMatroska(header: ByteArray): FileFormat {
        var position = ebmlSignature.size
        val headerSize = readVint(header, position) ?: return FileFormat.Unknown
        position += headerSize.length
        val end = minOf(position.toLong() + headerSize.value, header.size.toLong()).toInt()

        while (position < end) {
            val id = readElementId(header, position) ?: return FileFormat.Unknown
            position += id.length
            val size = readVint(header, position) ?: return FileFormat.Unknown
            position += size.length
            if (size.value > end - position) {
                return FileFormat.Unknown
            }
            if (id.value == EBML_DOC_TYPE_ID) {
                // EBML strings may be padded with zeros.
                val docType = String(header, position, size.value.toInt(), Charsets.US_ASCII).trimEnd('\u0000')
                return when (docType) {
                    MATROSKA_DOC_TYPE -> FileFormat.Matroska
                    WEBM_DOC_TYPE -> FileFormat.WebM
                    else -> FileFormat.Unknown
                }
            }
            position += size.value.toInt()
        }
        return FileFormat.Unknown
    }

    // An element ID keeps its length-marker bits; IDs are at most 4 bytes long.
    private fun readElementId(bytes: ByteArray,
                              offset: Int): Vint? {
        val vint = readVint(bytes, offset) ?: return null
        if (vint.length > 4) {
            return null
        }
        var id = 0L
        for (index in 0 until vint.length) {
            id = (id shl 8) or (bytes[offset + index].toLong() and 0xFF)
        }
        return Vint(id, vint.length)
    }

    // The count of leading zero bits in the first byte gives the length; the marker bit is dropped from the value.
    private fun readVint(bytes: ByteArray,
                         offset: Int): Vint? {
        if (offset >= bytes.size) {
            return null
        }
        val first = bytes[offset].toInt() and 0xFF
        if (first == 0) {
            return null
        }
        val length = Integer.numberOfLeadingZeros(first) - 23
        if (offset + length > bytes.size) {
            return null
        }
        var value = (first and (0xFF shr length)).toLong()
        for (index in 1 until length) {
            value = (value shl 8) or (bytes[offset + index].toLong() and 0xFF)
        }
        return Vint(value, length)
    }

    private fun hasTsSync(header: ByteArray,
                          firstOffset: Int,
                          packetSize: Int): Boolean {
        return (0 until TS_SYNC_COUNT).all {
            val offset = firstOffset + it * packetSize
            offset < header.size && header[offset] == TS_SYNC_BYTE
        }
    }

    private fun hasBmpInfoHeader(header: ByteArray): Boolean {
        if (header.size < BMP_INFO_HEADER_SIZE_OFFSET + 4) {
            return false
        }
        return readUInt32(header, BMP_INFO_HEADER_SIZE_OFFSET, ByteOrder.LITTLE_ENDIAN) in bmpInfoHeaderSizes
    }

    private fun readUInt32(bytes: ByteArray,
                           offset: Int,
                           order: ByteOrder): Long {
        return ByteBuffer.wrap(bytes, offset, 4).order(order).int.toLong() and 0xFFFFFFFFL
    }

    // Up to [count] bytes at [position]; fewer near the end of the file, none past it.
    private fun readAt(input: SeekableByteChannel,
                       position: Long,
                       count: Int): ByteArray {
        if (position < 0 || position >= input.size()) {
            return ByteArray(0)
        }
        val buffer = ByteBuffer.allocate(count)
        input.position(position)
        while (buffer.hasRemaining()) {
            if (input.read(buffer) <= 0) {
                break
            }
        }
        return buffer.array().copyOf(buffer.position())
    }

    private fun ByteArray.hasSignature(signature: ByteArray,
                                       offset: Int = 0): Boolean {
        if (size < offset + signature.size) {
            return false
        }
        return signature.indices.all { this[offset + it] == signature[it] }
    }

    private fun ascii(text: String): ByteArray = text.toByteArray(Charsets.US_ASCII)

    // endregion Methods

    private class Vint(val value: Long,
                       val length: Int)
}
