package com.prateekmahendrakar.metadatawiper.metadata.mpeg

/*
 * Reads the first channel name and provider from the start of a service description table (EN
 * 300 468), for the report only: the table is removed whole, so one that's cut off or damaged
 * just gives no name.
 */
object ServiceName {

    // region State

    private const val SERVICE_TABLE = 0x42
    private const val SERVICE_DESCRIPTOR = 0x48

    // From the table ID to the first service, and from a service's start to the length of its descriptors.
    private const val SERVICES_OFFSET = 11
    private const val DESCRIPTORS_LENGTH_OFFSET = 3
    private const val DESCRIPTORS_OFFSET = 5
    private const val LENGTH_MASK = 0x0FFF

    // The first byte of a text names its character set when it's below 0x20.
    private const val UTF8_MARKER = 0x15
    private const val FIRST_PRINTABLE = 0x20

    // endregion State

    // region Methods

    // "name, provider" from the unit-start payload in [from, to) of [bytes], or "" if there's none.
    fun read(bytes: ByteArray,
             from: Int,
             to: Int): String {
        val payload = bytes.copyOfRange(from, to)
        val table = 1 + (u8(payload, 0) ?: return "")
        if (u8(payload, table) != SERVICE_TABLE) {
            return ""
        }
        val service = table + SERVICES_OFFSET
        val high = u8(payload, service + DESCRIPTORS_LENGTH_OFFSET) ?: return ""
        val low = u8(payload, service + DESCRIPTORS_LENGTH_OFFSET + 1) ?: return ""
        val descriptors = service + DESCRIPTORS_OFFSET
        return find(payload, descriptors, descriptors + (((high shl 8) or low) and LENGTH_MASK))
    }

    private fun find(payload: ByteArray,
                     start: Int,
                     end: Int): String {
        var position = start
        while (position < end) {
            val tag = u8(payload, position) ?: return ""
            val length = u8(payload, position + 1) ?: return ""
            if (tag == SERVICE_DESCRIPTOR) {
                // The service type, then the provider and the name, each after its length.
                val providerStart = position + 3
                val provider = text(payload, providerStart) ?: return ""
                val nameStart = providerStart + 1 + (u8(payload, providerStart) ?: 0)
                val name = text(payload, nameStart) ?: return ""
                return listOf(name, provider).filter { it.isNotBlank() }.joinToString()
            }
            position += 2 + length
        }
        return ""
    }

    // The text whose length is at [position], or null when it runs past the packet.
    private fun text(payload: ByteArray,
                     position: Int): String? {
        val length = u8(payload, position) ?: return null
        val start = position + 1
        if (start + length > payload.size) {
            return null
        }
        val bytes = payload.copyOfRange(start, start + length)
        val marker = u8(bytes, 0) ?: return ""
        return when {
            marker == UTF8_MARKER -> String(bytes, 1, length - 1, Charsets.UTF_8)
            marker < FIRST_PRINTABLE -> String(bytes, 1, length - 1, Charsets.ISO_8859_1)
            else -> String(bytes, Charsets.ISO_8859_1)
        }
    }

    private fun u8(bytes: ByteArray,
                   index: Int): Int? = bytes.getOrNull(index)?.let { it.toInt() and 0xFF }

    // endregion Methods
}
