package com.prateekmahendrakar.metadatawiper.metadata.ebml

import com.prateekmahendrakar.metadatawiper.metadata.io.BlankedRange

// Writes EBML elements for the parts of a Matroska file a strip rebuilds, with the shortest size that fits.
object EbmlWriter {

    // region State

    private const val MAX_SIZE_LENGTH = 8
    private const val MIN_VOID_LENGTH = 2L

    // endregion State

    // region Methods

    fun element(id: Long,
                data: ByteArray): ByteArray = id(id) + size(data.size.toLong(), sizeLength(data.size.toLong())) + data

    fun text(id: Long,
             value: String): ByteArray = element(id, value.toByteArray(Charsets.UTF_8))

    fun unsigned(id: Long,
                 value: Long): ByteArray {
        val length = maxOf(1, (64 - java.lang.Long.numberOfLeadingZeros(value) + 7) / 8)
        return element(id, ByteArray(length) { (value shr (8 * (length - 1 - it))).toByte() })
    }

    /*
     * [element] rewritten in place to hold [content], then a Void of zeros up to its old end, so
     * nothing after it moves. A Void can't be 1 byte long, so the size field is widened by a byte
     * instead when that's all that's left. Null when [content] doesn't fit.
     */
    fun rewrite(element: EbmlElement,
                content: ByteArray): BlankedRange? {
        val idBytes = id(element.id)
        for (length in 1..MAX_SIZE_LENGTH) {
            val dataLength = element.span.length - idBytes.size - length
            val spare = dataLength - content.size
            if (spare < 0) {
                return null
            }
            if (dataLength >= unknownSize(length) || spare == 1L) {
                continue
            }
            val void = if (spare >= MIN_VOID_LENGTH) VoidWriter.header(spare) else ByteArray(0)
            return BlankedRange(element.span, idBytes + size(dataLength, length) + content + void)
        }
        return null
    }

    private fun id(id: Long): ByteArray {
        val length = (64 - java.lang.Long.numberOfLeadingZeros(id) + 7) / 8
        return ByteArray(length) { (id shr (8 * (length - 1 - it))).toByte() }
    }

    // Every value bit set means "unknown size", so that value is never written.
    private fun sizeLength(value: Long): Int {
        var length = 1
        while (value >= unknownSize(length)) {
            length++
        }
        return length
    }

    private fun size(value: Long,
                     length: Int): ByteArray {
        val bytes = ByteArray(length) { (value shr (8 * (length - 1 - it))).toByte() }
        bytes[0] = (bytes[0].toInt() or (0x80 shr (length - 1))).toByte()
        return bytes
    }

    private fun unknownSize(length: Int): Long = (1L shl (7 * length)) - 1

    // endregion Methods
}
