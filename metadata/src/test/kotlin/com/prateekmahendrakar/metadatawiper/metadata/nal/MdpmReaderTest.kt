package com.prateekmahendrakar.metadatawiper.metadata.nal

import com.prateekmahendrakar.metadatawiper.metadata.Iso6709
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class MdpmReaderTest {

    // region State

    private val date = 0x18 to bytes(0x00, 0x20, 0x26, 0x09)
    private val time = 0x19 to bytes(0x12, 0x14, 0x30, 0x00)
    private val south = listOf(0xB1 to bytes('S'.code, 0, 0, 0), 0xB2 to rational(48), 0xB3 to rational(30), 0xB4 to rational(0))
    private val west = listOf(0xB5 to bytes('W'.code, 0, 0, 0), 0xB6 to rational(2), 0xB7 to rational(15), 0xB8 to rational(0))

    // endregion State

    // region Methods

    @Test
    fun readsADateAndAPositionInTheSouthAndWest() {
        val reader = MdpmReader(mdpm(date, time, *south.toTypedArray(), *west.toTypedArray()))

        assertTrue(reader.hasGps)
        assertEquals("2026:09:12 14:30:00", reader.recordingDate())
        assertEquals(Iso6709.format(-48.5, -2.25), reader.coordinates())
    }

    @Test
    fun recognizesOnlyAWholeHeader() {
        assertFalse(MdpmReader("MDP".toByteArray()).isMdpm)
        assertFalse(MdpmReader("MDPX\u0000".toByteArray()).isMdpm)
        assertTrue(MdpmReader(mdpm()).isMdpm)
    }

    // An entry count past the data stops at the last whole entry.
    @Test
    fun readsTheEntriesThatFit() {
        val reader = MdpmReader(mdpm(date, time, count = 9))
        assertEquals("2026:09:12 14:30:00", reader.recordingDate())
        assertFalse(reader.hasGps)
        assertFalse(MdpmReader(mdpm()).hasGps)
    }

    @Test
    fun readsNoDateWithoutBothPartsInDecimalDigits() {
        assertNull(MdpmReader(mdpm(date)).recordingDate())
        assertNull(MdpmReader(mdpm(date, 0x19 to bytes(0xA2, 0x14, 0x30, 0x00))).recordingDate())
        assertNull(MdpmReader(mdpm(date, 0x19 to bytes(0x1A, 0x14, 0x30, 0x00))).recordingDate())
    }

    @Test
    fun readsNoPositionWithoutEveryPart() {
        val zeroDenominator = 0xB3 to bytes(0, 30, 0, 0)
        val cases = listOf(south,
                           west + south.filter { it.first != 0xB3 },
                           west + south.filter { it.first != 0xB3 } + zeroDenominator)
        for (entries in cases) {
            assertEquals("", MdpmReader(mdpm(*entries.toTypedArray())).coordinates())
        }
    }

    private fun mdpm(vararg entries: Pair<Int, ByteArray>,
                     count: Int = entries.size): ByteArray {
        return "MDPM".toByteArray() + count.toByte() + entries.fold(ByteArray(0)) { all, [tag, data] -> all + tag.toByte() + data }
    }

    private fun rational(numerator: Int): ByteArray = bytes(0, numerator, 0, 1)

    private fun bytes(vararg values: Int): ByteArray = ByteArray(values.size) { values[it].toByte() }

    // endregion Methods
}
