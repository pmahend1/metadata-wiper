package com.prateekmahendrakar.metadatawiper.metadata.flac

import com.prateekmahendrakar.metadatawiper.metadata.audiotag.VorbisCommentReader
import java.nio.ByteBuffer
import kotlin.random.Random

// Builds FLAC bytes for tests. The frames aren't decodable audio, only noise between a valid header and its CRC-16, which is all the handler reads.
object FlacBuilder {

    // region State

    val frames: ByteArray = (0 until 3).fold(ByteArray(0)) { all, index ->
        all + frame(index, Random(index).nextBytes(200))
    }

    // endregion State

    // region Methods

    // [sizeCodes] says how long the block is and its sample rate. Some codes put the value itself in [sizes].
    fun frame(number: Int,
              content: ByteArray,
              sizeCodes: Int = 0xC9,
              sizes: ByteArray = ByteArray(0)): ByteArray {
        val header = byteArrayOf(0xFF.toByte(), 0xF8.toByte(), sizeCodes.toByte(), 0x18, number.toByte()) + sizes
        val body = header + crc(header, polynomial = 0x07, bits = 8) + content
        return body + crc(body, polynomial = 0x8005, bits = 16)
    }

    private fun crc(data: ByteArray,
                    polynomial: Int,
                    bits: Int): ByteArray {
        val mask = (1 shl bits) - 1
        val value = data.fold(0) { start, byte ->
            (0 until 8).fold(start xor ((byte.toInt() and 0xFF) shl (bits - 8))) { crc, _ ->
                if (crc shr (bits - 1) == 1) (crc shl 1 xor polynomial) and mask else crc shl 1
            }
        }
        return ByteArray(bits / 8) { (value shr (bits - 8 * (it + 1))).toByte() }
    }

    fun streamInfo(): ByteArray = Random(42).nextBytes(34)

    // The blocks in order, the last one flagged, then [audio].
    fun flac(blocks: List<Pair<Int, ByteArray>>,
             audio: ByteArray = frames): ByteArray {
        val body = blocks.mapIndexed { index, [type, data] -> block(type, data, isLast = index == blocks.lastIndex) }
        return "fLaC".toByteArray() + body.fold(ByteArray(0)) { all, block -> all + block } + audio
    }

    fun block(type: Int,
              data: ByteArray,
              isLast: Boolean = false): ByteArray = FlacBlockReader.header(type, data.size.toLong(), isLast) + data

    fun comment(vendor: String,
                vararg fields: String): ByteArray {
        return VorbisCommentReader.write(vendor.toByteArray(), fields.map { it.toByteArray(Charsets.UTF_8) })
    }

    fun picture(image: ByteArray,
                description: String = "",
                type: Int = 3,
                mimeType: String = "image/jpeg"): ByteArray {
        val mime = mimeType.toByteArray()
        val text = description.toByteArray()
        return ByteBuffer.allocate(32 + mime.size + text.size + image.size)
                         .putInt(type)
                         .putInt(mime.size).put(mime)
                         .putInt(text.size).put(text)
                         .putInt(32).putInt(24).putInt(24).putInt(0)
                         .putInt(image.size).put(image)
                         .array()
    }

    // endregion Methods
}
