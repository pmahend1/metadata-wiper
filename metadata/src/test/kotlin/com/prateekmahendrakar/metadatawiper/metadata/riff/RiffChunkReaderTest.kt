package com.prateekmahendrakar.metadatawiper.metadata.riff

import com.prateekmahendrakar.metadatawiper.metadata.MalformedFileException
import com.prateekmahendrakar.metadatawiper.metadata.io.BinaryReader
import com.prateekmahendrakar.metadatawiper.metadata.io.ByteArrayChannel
import com.prateekmahendrakar.metadatawiper.metadata.riff.RiffBuilder.ascii
import com.prateekmahendrakar.metadatawiper.metadata.riff.RiffBuilder.chunk
import com.prateekmahendrakar.metadatawiper.metadata.riff.RiffBuilder.riff
import org.junit.Assert.assertEquals
import org.junit.Assert.assertThrows
import org.junit.Test

class RiffChunkReaderTest {

    // region Methods

    @Test
    fun readsTheChunksOfAForm() {
        val bytes = riff("WAVE", chunk("fmt ", ByteArray(16)), chunk("data", ByteArray(3)))
        assertEquals(listOf("fmt ", "data"), reader(bytes).read("WAVE").map { it.fourCc })
    }

    @Test
    fun rejectsDamagedForms() {
        val wave = riff("WAVE", chunk("data", ByteArray(2)))
        val cases = mapOf("no chunks" to riff("WAVE"),
                          "not a RIFF" to ascii("RIFX") + wave.copyOfRange(4, wave.size),
                          "other form type" to riff("AVI ", chunk("data", ByteArray(2))),
                          "file cut short" to wave.copyOf(wave.size - 2),
                          "chunk header past its parent" to riff("WAVE", chunk("data", ByteArray(2)), ByteArray(4)))
        for ([name, bytes] in cases) {
            assertThrows(name, MalformedFileException::class.java) { reader(bytes).read("WAVE") }
        }
    }

    private fun reader(bytes: ByteArray): RiffChunkReader = RiffChunkReader(BinaryReader(ByteArrayChannel(bytes)))

    // endregion Methods
}
