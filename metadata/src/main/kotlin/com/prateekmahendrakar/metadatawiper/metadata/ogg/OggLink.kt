package com.prateekmahendrakar.metadatawiper.metadata.ogg

import com.prateekmahendrakar.metadatawiper.metadata.MalformedFileException
import com.prateekmahendrakar.metadatawiper.metadata.UnsupportedFileException
import com.prateekmahendrakar.metadatawiper.metadata.UnsupportedReason
import com.prateekmahendrakar.metadatawiper.metadata.io.FileSpan

/*
 * One link of an Ogg file, read page by page: a single logical stream from its
 * beginning-of-stream page to its last page. The identification packet fills the first page
 * alone, and the page that ends the last header packet holds nothing else, as the Vorbis and
 * Opus specs require. That's what lets the header pages be laid out again without touching a
 * single audio page.
 */
class OggLink(identification: OggPage) {

    // region State

    private val assembler = OggPacketAssembler()
    private val packets = mutableListOf<ByteArray>()

    val serial = identification.serial
    val identificationSequence = identification.sequence
    val identificationEnd = identification.span.end
    val codec: OggCodec

    // The comment and, for Vorbis, the setup header, once both are complete.
    val headerPackets: List<ByteArray>
        get() = packets

    // The pages after the identification page that carry the other header packets.
    var headerSpan: FileSpan? = null
        private set

    var lastHeaderSequence = 0
        private set

    var lastHeaderPageEndsStream = false
        private set

    var end = identification.span.end
        private set

    var hasEnded = identification.isEnd
        private set

    val hasOnlyIdentification: Boolean
        get() = end == identificationEnd

    // endregion State

    init {
        val identificationPackets = assembler.add(identification)
        if (identificationPackets.size != 1 || assembler.isOpen) {
            throw MalformedFileException("Ogg stream at offset ${identification.start} doesn't start with a page holding one packet")
        }
        codec = OggCodec.of(identificationPackets.single())
                ?: throw UnsupportedFileException(UnsupportedReason.NotYetSupported, "Ogg stream isn't Vorbis or Opus")
    }

    // region Methods

    fun add(page: OggPage) {
        if (page.serial != serial) {
            throw UnsupportedFileException(UnsupportedReason.NotYetSupported, "Multiplexed Ogg streams aren't supported")
        }
        if (hasEnded) {
            throw MalformedFileException("Ogg page at offset ${page.start} follows the end of its stream")
        }
        if (headerSpan == null) {
            addHeaderPage(page)
        }
        end = page.span.end
        hasEnded = page.isEnd
    }

    private fun addHeaderPage(page: OggPage) {
        packets += assembler.add(page)
        val needed = codec.headerPacketCount - 1
        if (packets.size < needed) {
            return
        }
        if (packets.size > needed || assembler.isOpen) {
            throw MalformedFileException("Ogg audio starts on the page that ends the headers, at offset ${page.start}")
        }
        if (codec.isComment(packets.first()) == false) {
            throw MalformedFileException("Ogg stream at offset ${page.start} has no comment header")
        }
        headerSpan = FileSpan(identificationEnd, page.span.end)
        lastHeaderSequence = page.sequence
        lastHeaderPageEndsStream = page.isEnd
    }

    // endregion Methods
}
