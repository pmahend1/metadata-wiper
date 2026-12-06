package com.prateekmahendrakar.metadatawiper.metadata.flac

import com.prateekmahendrakar.metadatawiper.metadata.audiotag.VorbisCommentReader
import java.nio.ByteBuffer
import kotlin.random.Random

// Builds FLAC bytes for tests. The frames aren't decodable audio, only sync codes and noise, which is all the handler reads.
object FlacBuilder {

    // region State

    val frames: ByteArray = (0 until 3).fold(ByteArray(0)) { all, index ->
        all + byteArrayOf(0xFF.toByte(), 0xF8.toByte()) + Random(index).nextBytes(200)
    }

    // endregion State

    // region Methods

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
