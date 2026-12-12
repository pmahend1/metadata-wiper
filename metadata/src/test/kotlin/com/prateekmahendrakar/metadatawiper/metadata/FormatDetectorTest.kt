package com.prateekmahendrakar.metadatawiper.metadata

import com.prateekmahendrakar.metadatawiper.metadata.audiotag.Id3Builder
import com.prateekmahendrakar.metadatawiper.metadata.io.ByteArrayChannel
import com.prateekmahendrakar.metadatawiper.metadata.mpegaudio.AudioFrames
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.File
import java.nio.channels.FileChannel
import kotlin.random.Random

class FormatDetectorTest {

    @Test
    fun detectsEachSupportedSignature() {
        val cases = mapOf(bytes(0xFF, 0xD8, 0xFF, 0xE0) to FileFormat.Jpeg,
                          bytes(0x89, 0x50, 0x4E, 0x47, 0x0D, 0x0A, 0x1A, 0x0A) to FileFormat.Png,
                          ascii("GIF87a") to FileFormat.Gif,
                          ascii("GIF89a") to FileFormat.Gif,
                          ascii("RIFF") + bytes(0x24, 0, 0, 0) + ascii("WEBPVP8 ") to FileFormat.WebP,
                          ftyp("heic", "mif1", "heic") to FileFormat.Heif,
                          ftyp("mif1", "mif1", "miaf") to FileFormat.Heif,
                          ftyp("avif", "mif1", "avif") to FileFormat.Avif,
                          ftyp("mif1", "mif1", "avif") to FileFormat.Avif,
                          ftyp("avis", "avis", "msf1") to FileFormat.Avif,
                          bmp(infoHeaderSize = 40) to FileFormat.Bmp,
                          bmp(infoHeaderSize = 124) to FileFormat.Bmp,
                          bytes(0x49, 0x49, 0x2A, 0x00) to FileFormat.Tiff,
                          bytes(0x4D, 0x4D, 0x00, 0x2A) to FileFormat.Tiff,
                          ftyp("isom", "isom", "iso2", "avc1", "mp41") to FileFormat.Mp4,
                          ftyp("mp42", "mp42", "isom") to FileFormat.Mp4,
                          ftyp("M4V ", "M4V ", "M4A ", "mp42") to FileFormat.Mp4,
                          ftyp("XAVC", "XAVC", "mp42") to FileFormat.Mp4,
                          ftyp("abcd", "abcd", "isom") to FileFormat.Mp4,
                          ftyp("qt  ", "qt  ") to FileFormat.QuickTime,
                          ftyp("abcd", "qt  ") to FileFormat.QuickTime,
                          ftyp("3gp4", "isom", "3gp4") to FileFormat.ThreeGpp,
                          ftyp("3g2a", "3g2a") to FileFormat.ThreeGpp,
                          box(0x20, "moov") to FileFormat.QuickTime,
                          box(0x08, "wide") to FileFormat.QuickTime,
                          box(0x01, "mdat") to FileFormat.QuickTime,
                          ebml("matroska") to FileFormat.Matroska,
                          ebml("webm") to FileFormat.WebM,
                          ebml("webm", padding = 2) to FileFormat.WebM,
                          ascii("RIFF") + bytes(0x24, 0, 0, 0) + ascii("AVI LIST") to FileFormat.Avi,
                          bytes(0x00, 0x00, 0x01, 0xBA, 0x44) to FileFormat.MpegPs,
                          transportStream(packetSize = 188, syncOffset = 0) to FileFormat.MpegTs,
                          transportStream(packetSize = 192, syncOffset = 4) to FileFormat.MpegTs,
                          ftyp("M4A ", "M4A ", "mp42", "isom") to FileFormat.M4a,
                          ftyp("M4B ", "M4B ", "mp42") to FileFormat.M4a,
                          ftyp("M4P ", "M4P ", "mp42") to FileFormat.M4a,
                          ftyp("F4A ", "F4A ") to FileFormat.M4a,
                          ftyp("F4B ", "F4B ") to FileFormat.M4a,
                          ascii("RIFF") + bytes(0x24, 0, 0, 0) + ascii("WAVEfmt ") to FileFormat.Wav,
                          ascii("RF64") + bytes(0xFF, 0xFF, 0xFF, 0xFF) + ascii("WAVEds64") to FileFormat.Wav,
                          ascii("BW64") + bytes(0xFF, 0xFF, 0xFF, 0xFF) + ascii("WAVEds64") to FileFormat.Wav,
                          ascii("fLaC") + bytes(0x00, 0x00, 0x00, 0x22) to FileFormat.Flac,
                          oggPage(bytes(0x01) + ascii("vorbis")) to FileFormat.Ogg,
                          oggPage(ascii("OpusHead")) to FileFormat.Opus,
                          oggPage(bytes(0x7F) + ascii("FLAC")) to FileFormat.Ogg,
                          oggPage(bytes(0x80) + ascii("theora")) to FileFormat.Ogg,
                          ascii("#!AMR\n") + bytes(0x3C) to FileFormat.Amr,
                          ascii("#!AMR_MC1.0\n") to FileFormat.Amr,
                          ascii("#!AMR-WB\n") + bytes(0x2C) to FileFormat.AmrWb,
                          ascii("#!AMR-WB_MC1.0\n") to FileFormat.AmrWb,
                          AudioFrames.mp3Stream(2) to FileFormat.Mp3,
                          AudioFrames.adtsStream(2) to FileFormat.Aac)

        for ([header, expected] in cases) {
            assertEquals(expected, FormatDetector.detect(header))
        }
    }

    // A HEIC with an image sequence still lists video brands, but it's an image first.
    @Test
    fun prefersImageBrandsOverVideoBrands() {
        assertEquals(FileFormat.Heif, FormatDetector.detect(ftyp("msf1", "msf1", "isom", "mp41")))
        assertEquals(FileFormat.Avif, FormatDetector.detect(ftyp("avis", "avis", "iso8", "mp41")))
    }

    @Test
    fun reportsUnknownForOtherFiles() {
        val cases = listOf(ByteArray(0),
                           bytes(0xFF, 0xD8),
                           ascii("GIF8"),
                           ascii("RIFX") + bytes(0x24, 0, 0, 0) + ascii("WAVEfmt "),
                           // RF64 always puts 0xFFFFFFFF in the RIFF size.
                           ascii("RF64") + bytes(0x24, 0, 0, 0) + ascii("WAVEds64"),
                           ascii("%PDF"),
                           bmp(infoHeaderSize = 7),
                           ascii("BM"),
                           // CR3 raw photos share the container.
                           ftyp("crx ", "crx ", "isom"),
                           ftyp("abcd", "efgh"),
                           box(0x04, "moov"),
                           box(0x20, "trak"),
                           ebml("mkv3"),
                           ebmlWithoutDocType(),
                           bytes(0x1A, 0x45, 0xDF, 0xA3),
                           // EBML headers whose sizes are zero, cut off, too long for an ID, or past the header.
                           bytes(0x1A, 0x45, 0xDF, 0xA3, 0x00),
                           bytes(0x1A, 0x45, 0xDF, 0xA3, 0x40),
                           bytes(0x1A, 0x45, 0xDF, 0xA3, 0x88, 0x08, 0, 0, 0, 0, 0x81, 0),
                           bytes(0x1A, 0x45, 0xDF, 0xA3, 0x84, 0x42, 0x82, 0x88),
                           // A lone 0x47 is just a 'G', not a transport stream.
                           ascii("Gx") + ByteArray(400),
                           transportStream(packetSize = 188, syncOffset = 0).copyOf(300),
                           // Only the first page of an Ogg stream has the beginning-of-stream flag.
                           oggPage(ascii("OpusHead")).also { it[5] = 0 },
                           oggPage(ascii("OpusHead")).also { it[4] = 1 },
                           ascii("#!AMR"),
                           ascii("ID3 is a tagging format for MP3 files.\n"),
                           // One plausible MPEG audio header, with no matching one where the frame ends.
                           AudioFrames.mp3() + Random(3).nextBytes(400),
                           AudioFrames.mp3() + byteArrayOf(0xFF.toByte(), 0xFB.toByte(), 0x94.toByte(), 0x64),
                           AudioFrames.adts() + ByteArray(64),
                           // A single frame, and an ADTS frame followed by one at another sample rate.
                           AudioFrames.mp3(),
                           AudioFrames.adts() + AudioFrames.adts().also { it[2] = 0x54 },
                           // An ftyp too short for a brand, and an Ogg page cut before its header ends.
                           bytes(0, 0, 0, 8) + ascii("ftyp"),
                           ascii("OggS") + bytes(0x00, 0x02),
                           // EBML children whose ID or size isn't a valid number.
                           bytes(0x1A, 0x45, 0xDF, 0xA3, 0x82, 0x00, 0x00),
                           bytes(0x1A, 0x45, 0xDF, 0xA3, 0x84, 0x42, 0x82, 0x00, 0x00))

        for (header in cases) {
            assertEquals(FileFormat.Unknown, FormatDetector.detect(header))
        }
    }

    @Test
    fun detectsAudioBehindLeadingId3Tags() {
        val id3 = Id3Builder.tag(listOf(Id3Builder.textFrame("TIT2", "Title")))
        val withFooter = Id3Builder.tag(listOf(Id3Builder.textFrame("TIT2", "Title")), flags = Id3Builder.FLAG_FOOTER)
        val cases = mapOf(id3 + AudioFrames.mp3Stream(2) to FileFormat.Mp3,
                          id3 + id3 + Id3Builder.tag(emptyList(), majorVersion = 3, padding = 20) + AudioFrames.mp3Stream(2) to FileFormat.Mp3,
                          withFooter + AudioFrames.mp3Stream(2) to FileFormat.Mp3,
                          id3 + AudioFrames.adtsStream(2) to FileFormat.Aac,
                          id3 + ascii("fLaC") + bytes(0x00, 0x00, 0x00, 0x22) to FileFormat.Flac)

        for ([bytes, expected] in cases) {
            assertEquals(expected, FormatDetector.detect(ByteArrayChannel(bytes)))
        }
    }

    // A cover-art tag pushes the audio far past the 512-byte header, so only the channel overload finds it.
    @Test
    fun readsPastTheHeaderForALargeId3Tag() {
        val cover = Id3Builder.frame("APIC", bytes(0x00) + Id3Builder.latin1("image/jpeg") + bytes(0x03, 0x00) + ByteArray(2_000_000))
        val bytes = Id3Builder.tag(listOf(cover)) + AudioFrames.mp3Stream(2)

        assertEquals(FileFormat.Mp3, FormatDetector.detect(ByteArrayChannel(bytes)))
        assertEquals(FileFormat.Unknown, FormatDetector.detect(bytes.copyOf(FormatDetector.HEADER_SIZE)))
    }

    @Test
    fun reportsUnknownForAnythingElseBehindId3() {
        val id3 = Id3Builder.tag(listOf(Id3Builder.textFrame("TIT2", "Title")))
        val nineTags = (0 until 9).fold(ByteArray(0)) { all, _ -> all + id3 }
        val cases = mapOf("nothing" to id3,
                          "a JPEG" to id3 + bytes(0xFF, 0xD8, 0xFF, 0xE0) + ByteArray(100),
                          "a WAV" to id3 + ascii("RIFF") + bytes(0x24, 0, 0, 0) + ascii("WAVEfmt "),
                          "a single MPEG frame" to id3 + AudioFrames.mp3(),
                          "a tag past the end" to id3.copyOf(id3.size - 1),
                          "nine stacked tags" to nineTags + AudioFrames.mp3Stream(2))

        for ([name, bytes] in cases) {
            assertEquals(name, FileFormat.Unknown, FormatDetector.detect(ByteArrayChannel(bytes)))
        }
    }

    @Test
    fun neverThrowsOnRandomHeaders() {
        val random = Random(42)
        repeat(10_000) {
            FormatDetector.detect(random.nextBytes(random.nextInt(0, FormatDetector.HEADER_SIZE + 1)))
        }
    }

    // A brand list that claims to be longer than the header must not read past the end.
    @Test
    fun handlesFtypBoxLargerThanHeader() {
        val header = ftyp("heic", "mif1").also { it[3] = 0x7F }
        assertEquals(FileFormat.Heif, FormatDetector.detect(header))
    }

    @Test
    fun detectsPdfAfterUpToAKilobyteOfJunk() {
        val header = ascii("%PDF-1.7\n")
        assertEquals(FileFormat.Pdf, FormatDetector.detect(header))
        assertEquals(FileFormat.Pdf, FormatDetector.detect(ascii(" ".repeat(700)) + header))
        assertEquals(FileFormat.Pdf, FormatDetector.detect(ByteArrayChannel(ascii(" ".repeat(1015)) + header)))
        assertEquals(FileFormat.Unknown, FormatDetector.detect(ByteArrayChannel(ascii(" ".repeat(1100)) + header)))
        assertEquals(FileFormat.Unknown, FormatDetector.detect(ascii("%PDF")))
    }

    @Test
    fun detectsEveryFixture() {
        val formatsByPrefix = mapOf("jpeg-" to FileFormat.Jpeg,
                                    "png-" to FileFormat.Png,
                                    "webp-" to FileFormat.WebP,
                                    "heif-" to FileFormat.Heif,
                                    "avif-" to FileFormat.Avif,
                                    "gif-" to FileFormat.Gif,
                                    "bmp-" to FileFormat.Bmp,
                                    "mp4-" to FileFormat.Mp4,
                                    "m4v-" to FileFormat.Mp4,
                                    "mov-" to FileFormat.QuickTime,
                                    "3gp-" to FileFormat.ThreeGpp,
                                    "mkv-" to FileFormat.Matroska,
                                    "webm-" to FileFormat.WebM,
                                    "avi-" to FileFormat.Avi,
                                    "ts-" to FileFormat.MpegTs,
                                    "m2ts-" to FileFormat.MpegTs,
                                    "mp3-" to FileFormat.Mp3,
                                    "aac-" to FileFormat.Aac,
                                    "m4a-" to FileFormat.M4a,
                                    // Phone recorders write `.m4a` files with an `isom` brand.
                                    "m4a-isom" to FileFormat.Mp4,
                                    "flac-" to FileFormat.Flac,
                                    "ogg-" to FileFormat.Ogg,
                                    "opus-" to FileFormat.Opus,
                                    "wav-" to FileFormat.Wav,
                                    "pdf-" to FileFormat.Pdf)
        val fixtures = File(javaClass.getResource("/fixtures")!!.toURI()).listFiles()!!.sortedBy { it.name }
        assertTrue(fixtures.isNotEmpty())

        for (fixture in fixtures) {
            val expected = formatsByPrefix.entries.filter { fixture.name.startsWith(it.key) }
                                                  .maxBy { it.key.length }
                                                  .value
            val detected = FileChannel.open(fixture.toPath()).use { FormatDetector.detect(it) }
            assertEquals(fixture.name, expected, detected)
        }
    }

    private fun ftyp(majorBrand: String,
                     vararg compatibleBrands: String): ByteArray {
        val size = 16 + compatibleBrands.size * 4
        val body = ascii("ftyp") + ascii(majorBrand) + ByteArray(4) + compatibleBrands.fold(ByteArray(0)) { all, brand -> all + ascii(brand) }
        return bytes(0, 0, 0, size) + body
    }

    private fun box(size: Int,
                    type: String): ByteArray = bytes(0, 0, 0, size) + ascii(type) + ByteArray(8)

    // EBMLVersion, then DocType, as mkvmerge and browsers write the header.
    private fun ebml(docType: String,
                     padding: Int = 0): ByteArray {
        val docTypeBytes = ascii(docType) + ByteArray(padding)
        val children = bytes(0x42, 0x86, 0x81, 0x01) + bytes(0x42, 0x82, 0x80 or docTypeBytes.size) + docTypeBytes
        return bytes(0x1A, 0x45, 0xDF, 0xA3, 0x80 or children.size) + children + bytes(0x18, 0x53, 0x80, 0x67)
    }

    private fun ebmlWithoutDocType(): ByteArray {
        val children = bytes(0x42, 0x86, 0x81, 0x01)
        return bytes(0x1A, 0x45, 0xDF, 0xA3, 0x80 or children.size) + children
    }

    private fun transportStream(packetSize: Int,
                                syncOffset: Int): ByteArray {
        val bytes = ByteArray(packetSize * 3)
        for (packet in 0 until 3) {
            bytes[syncOffset + packet * packetSize] = 0x47
        }
        return bytes
    }

    // The first page of a stream: version 0, the beginning-of-stream flag, and one segment holding [packet].
    private fun oggPage(packet: ByteArray): ByteArray {
        return ascii("OggS") + bytes(0x00, 0x02) + ByteArray(20) + bytes(0x01, packet.size) + packet
    }

    private fun bmp(infoHeaderSize: Int): ByteArray = ascii("BM") + ByteArray(12) + bytes(infoHeaderSize, 0, 0, 0)

    private fun bytes(vararg values: Int): ByteArray = ByteArray(values.size) { values[it].toByte() }

    private fun ascii(text: String): ByteArray = text.toByteArray(Charsets.US_ASCII)
}
