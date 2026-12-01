package com.prateekmahendrakar.metadatawiper.metadata.ogg

import com.prateekmahendrakar.metadatawiper.metadata.audiotag.VorbisCommentReader
import kotlin.random.Random

/*
 * Builds Ogg bytes for tests. The packets aren't decodable audio, only the prefixes the
 * handler reads and noise. Header pages are laid out by OggPageWriter; the fixtures, which
 * ffmpeg wrote, are what check its pages against an independent muxer.
 */
object OggBuilder {

    // region State

    val vorbisIdentification = "\u0001vorbis".toByteArray(Charsets.ISO_8859_1) + Random(1).nextBytes(23)
    val vorbisSetup = "\u0005vorbis".toByteArray(Charsets.ISO_8859_1) + Random(2).nextBytes(300)
    val opusHead = "OpusHead".toByteArray(Charsets.ISO_8859_1) + Random(3).nextBytes(11)

    // endregion State

    // region Methods

    fun comment(codec: OggCodec,
                vendor: String,
                vararg fields: String,
                after: ByteArray = codec.commentSuffix): ByteArray {
        val body = VorbisCommentReader.write(vendor.toByteArray(), fields.map { it.toByteArray(Charsets.UTF_8) })
        return codec.commentPrefix.toByteArray(Charsets.ISO_8859_1) + body + after
    }

    fun audioPackets(count: Int,
                     seed: Int = 7): List<ByteArray> = List(count) { Random(seed + it).nextBytes(40 + it * 30) }

    /*
     * One logical stream: the identification page, [headers] laid out from sequence 1, then
     * each audio packet on its own page with a rising granule position, the last one ending
     * the stream.
     */
    fun stream(identification: ByteArray,
               headers: List<ByteArray>,
               audio: List<ByteArray> = audioPackets(3),
               serial: Int = 0x1234,
               endsStream: Boolean = true): ByteArray {
        val first = OggPageWriter.page(OggPage.BEGINNING_OF_STREAM, 0, serial, 0, lacing(identification), identification)
        val headerPages = OggPageWriter.paginate(headers, serial, firstSequence = 1)
        val audioPages = audio.mapIndexed { index, packet ->
            val flags = if (endsStream && index == audio.lastIndex) OggPage.END_OF_STREAM else 0
            OggPageWriter.page(flags, 960L * (index + 1), serial, headerPages.size + 1 + index, lacing(packet), packet)
        }
        return (listOf(first) + headerPages + audioPages).fold(ByteArray(0)) { all, page -> all + page }
    }

    fun vorbis(comment: ByteArray = comment(OggCodec.Vorbis, "Xiph.Org libVorbis I 20200704", "TITLE=Song", "ARTIST=Band", "DATE=2026"),
               audio: List<ByteArray> = audioPackets(3),
               serial: Int = 0x1234): ByteArray = stream(vorbisIdentification, listOf(comment, vorbisSetup), audio, serial)

    fun opus(comment: ByteArray = comment(OggCodec.Opus, "libopus 1.5", "ENCODER=Recorder 3.1", "LOCATION=48.858217, 2.2945"),
             audio: List<ByteArray> = audioPackets(3)): ByteArray = stream(opusHead, listOf(comment), audio)

    // Lacing for one packet that fits on one page.
    fun lacing(packet: ByteArray): ByteArray {
        val full = packet.size / OggPage.MAX_SEGMENT_SIZE
        return ByteArray(full) { OggPage.MAX_SEGMENT_SIZE.toByte() } + (packet.size % OggPage.MAX_SEGMENT_SIZE).toByte()
    }

    // endregion Methods
}
