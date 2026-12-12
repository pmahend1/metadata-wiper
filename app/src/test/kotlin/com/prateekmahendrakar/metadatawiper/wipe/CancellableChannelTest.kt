package com.prateekmahendrakar.metadatawiper.wipe

import org.junit.Assert.assertEquals
import org.junit.Assert.assertSame
import org.junit.Assert.assertThrows
import org.junit.Test
import java.io.File
import java.nio.ByteBuffer
import java.nio.channels.FileChannel
import java.nio.file.StandardOpenOption
import kotlin.coroutines.cancellation.CancellationException

class CancellableChannelTest {

    // region Methods

    @Test
    fun readsUntilCanceled() {
        withChannel(byteArrayOf(1, 2, 3, 4)) { file ->
            var isCanceled = false
            val channel = CancellableChannel(file) { isCanceled }
            val buffer = ByteBuffer.allocate(2)
            assertEquals(2, channel.read(buffer))
            assertEquals(2L, channel.position())

            isCanceled = true
            assertThrows(CancellationException::class.java) { channel.read(ByteBuffer.allocate(2)) }
        }
    }

    // Handlers chain position() and read(), so the chained call must still be checked.
    @Test
    fun positionReturnsTheCancellableChannel() {
        withChannel(byteArrayOf(1, 2, 3, 4)) { file ->
            val channel = CancellableChannel(file) { true }
            assertSame(channel, channel.position(1))
            assertEquals(4L, channel.size())
        }
    }

    @Test
    fun truncateReturnsTheCancellableChannel() {
        val file = File.createTempFile("cancellable", ".bin")
        try {
            file.writeBytes(byteArrayOf(1, 2, 3, 4))
            FileChannel.open(file.toPath(), StandardOpenOption.WRITE).use { writable ->
                val channel = CancellableChannel(writable) { false }
                assertSame(channel, channel.truncate(2))
            }
            assertEquals(2L, file.length())
        } finally {
            file.delete()
        }
    }

    private fun withChannel(bytes: ByteArray,
                            block: (FileChannel) -> Unit) {
        val file = File.createTempFile("cancellable", ".bin")
        try {
            file.writeBytes(bytes)
            FileChannel.open(file.toPath()).use(block)
        } finally {
            file.delete()
        }
    }

    // endregion Methods
}
