package com.prateekmahendrakar.metadatawiper.metadata.audiotag

import java.nio.ByteBuffer
import java.nio.ByteOrder

// Builds the tags taggers append after the audio: ID3v1, Enhanced TAG, APE and Lyrics3.
object TrailingTagBuilder {

    // region State

    const val APE_ITEM_BINARY = 1 shl 1

    private const val APE_FLAG_HAS_HEADER = 0x80000000.toInt()
    private const val APE_FLAG_IS_HEADER = 0x20000000

    // endregion State

    // region Methods

    // ID3v1.1 when [track] is given.
    fun id3v1(title: String = "",
              artist: String = "",
              album: String = "",
              year: String = "",
              comment: String = "",
              track: Int? = null,
              genre: Int = 255): ByteArray {
        val bytes = ByteArray(128)
        ascii("TAG").copyInto(bytes)
        latin1(title, 30).copyInto(bytes, 3)
        latin1(artist, 30).copyInto(bytes, 33)
        latin1(album, 30).copyInto(bytes, 63)
        latin1(year, 4).copyInto(bytes, 93)
        latin1(comment, if (track == null) 30 else 28).copyInto(bytes, 97)
        if (track != null) {
            bytes[126] = track.toByte()
        }
        bytes[127] = genre.toByte()
        return bytes
    }

    fun enhancedTag(title: String = "",
                    artist: String = "",
                    album: String = "",
                    genre: String = ""): ByteArray {
        val bytes = ByteArray(227)
        ascii("TAG+").copyInto(bytes)
        latin1(title, 60).copyInto(bytes, 4)
        latin1(artist, 60).copyInto(bytes, 64)
        latin1(album, 60).copyInto(bytes, 124)
        latin1(genre, 30).copyInto(bytes, 185)
        return bytes
    }

    // Each item is a key, a value and its item flags; APEv1 has no header and no item types.
    fun ape(items: List<Triple<String, ByteArray, Int>>,
            version: Int = 2000,
            withHeader: Boolean = version == 2000): ByteArray {
        val itemBytes = items.fold(ByteArray(0)) { all, (key, value, flags) ->
            all + u32(value.size) + u32(flags) + ascii(key) + 0 + value
        }
        val size = itemBytes.size + 32
        val flags = if (withHeader) APE_FLAG_HAS_HEADER else 0
        val header = if (withHeader) apeHeaderOrFooter(version, size, items.size, flags or APE_FLAG_IS_HEADER) else ByteArray(0)
        return header + itemBytes + apeHeaderOrFooter(version, size, items.size, flags)
    }

    fun apeText(key: String,
                value: String): Triple<String, ByteArray, Int> = Triple(key, value.toByteArray(Charsets.UTF_8), 0)

    fun lyrics3v1(lyrics: String): ByteArray = ascii("LYRICSBEGIN") + latin1(lyrics) + ascii("LYRICSEND")

    fun lyrics3v2(fields: List<Pair<String, String>>): ByteArray {
        val body = ascii("LYRICSBEGIN") + fields.fold(ByteArray(0)) { all, (id, value) ->
            all + ascii(id) + ascii("%05d".format(value.length)) + latin1(value)
        }
        return body + ascii("%06d".format(body.size)) + ascii("LYRICS200")
    }

    private fun apeHeaderOrFooter(version: Int,
                                  size: Int,
                                  itemCount: Int,
                                  flags: Int): ByteArray {
        return ascii("APETAGEX") + u32(version) + u32(size) + u32(itemCount) + u32(flags) + ByteArray(8)
    }

    private fun latin1(text: String,
                       width: Int): ByteArray = latin1(text).copyOf(width)

    private fun latin1(text: String): ByteArray = text.toByteArray(Charsets.ISO_8859_1)

    private fun u32(value: Int): ByteArray = ByteBuffer.allocate(4).order(ByteOrder.LITTLE_ENDIAN).putInt(value).array()

    private fun ascii(text: String): ByteArray = text.toByteArray(Charsets.US_ASCII)

    // endregion Methods
}
