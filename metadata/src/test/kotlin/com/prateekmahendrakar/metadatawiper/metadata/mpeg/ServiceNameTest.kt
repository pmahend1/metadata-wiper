package com.prateekmahendrakar.metadatawiper.metadata.mpeg

import com.prateekmahendrakar.metadatawiper.metadata.isobmff.TestBoxes.concat
import org.junit.Assert.assertEquals
import org.junit.Test

class ServiceNameTest {

    // region Methods

    @Test
    fun readsNameAndProvider() {
        val cases = mapOf("Channel 5, Provider" to descriptor("Provider".toByteArray(), "Channel 5".toByteArray()),
                          "Télé" to descriptor(ByteArray(0), byteArrayOf(0x15) + "Télé".toByteArray()),
                          "Télé, Fixture" to descriptor(byteArrayOf(0x05) + "Fixture".toByteArray(), "Télé".toByteArray(Charsets.ISO_8859_1)))
        for ([expected, descriptor] in cases) {
            assertEquals(expected, read(payload(descriptor)))
            assertEquals(expected, read(payload(byteArrayOf(0x5F, 1, 0) + descriptor)))
        }
    }

    @Test
    fun givesNothingWithoutAServiceDescriptor() {
        assertEquals("", read(payload(ByteArray(0))))
        assertEquals("", read(payload(byteArrayOf(0x5F, 1, 0))))
        assertEquals("", read(payload(descriptor("P".toByteArray(), "N".toByteArray())).also { it[1] = 0x46 }))
    }

    // Every byte of the table is needed, down to the name's last one.
    @Test
    fun givesNothingForATableCutOffAnywhere() {
        val whole = payload(descriptor("Provider".toByteArray(), "Channel 5".toByteArray()))
        for (length in whole.indices) {
            assertEquals("Cut at $length", "", read(whole.copyOf(length)))
        }
    }

    private fun read(payload: ByteArray): String = ServiceName.read(byteArrayOf(9, 9) + payload + 9, 2, 2 + payload.size)

    private fun descriptor(provider: ByteArray,
                           name: ByteArray): ByteArray {
        val body = concat(byteArrayOf(1, provider.size.toByte()), provider, byteArrayOf(name.size.toByte()), name)
        return byteArrayOf(0x48, body.size.toByte()) + body
    }

    // A pointer field, the table's 11 bytes before its services, then one service with [descriptors].
    private fun payload(descriptors: ByteArray): ByteArray {
        val table = byteArrayOf(0x42) + ByteArray(10)
        val service = byteArrayOf(0, 1, 0xFC.toByte(), 0x80.toByte(), descriptors.size.toByte())
        return concat(byteArrayOf(0), table, service, descriptors)
    }

    // endregion Methods
}
