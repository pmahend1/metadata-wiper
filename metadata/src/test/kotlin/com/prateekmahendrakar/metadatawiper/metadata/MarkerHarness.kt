package com.prateekmahendrakar.metadatawiper.metadata

import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue

/*
 * Checks files with a marker planted where metadata can hide. Either the marker is gone from
 * every byte of the cleaned file, media included, or a warning says what was kept. Nothing is
 * masked or skipped, because that's how the camcorder data in MKV and AVI went unnoticed.
 */
class MarkerHarness(handler: FormatHandler) {

    // region State

    private val harness = HandlerHarness(handler)

    companion object {
        const val TEXT = "PlantedMarker42"
        val bytes = TEXT.toByteArray(Charsets.US_ASCII)
    }

    // endregion State

    // region Methods

    fun fixture(name: String): ByteArray = harness.fixture(name)

    fun assertRemoved(cases: Map<String, ByteArray>) {
        val survivors = cases.filter { [name, input] ->
            assertHoldsMarker(name, input)
            val outputs = listOf(StripOptions(), StripOptions(keepColorProfile = false, keepOrientation = false, keepMediaInfo = false)).map { options ->
                val output = harness.strip(input, options).first
                assertArrayEquals("$name isn't stable", output, harness.strip(output, options).first)
                output
            }
            outputs.any { harness.indexOf(it, bytes) >= 0 }
        }
        assertEquals("Kept without a warning", emptySet<String>(), survivors.keys)
    }

    fun assertWarned(cases: Map<String, ByteArray>,
                     warning: MetadataWarning) {
        for ([name, input] in cases) {
            assertHoldsMarker(name, input)
            assertTrue("$name: ${harness.inspect(input).warnings}", warning in harness.inspect(input).warnings)
            assertTrue(name, warning in harness.strip(input).second.warnings)
        }
    }

    private fun assertHoldsMarker(name: String,
                                  input: ByteArray) = assertTrue("$name has no marker", harness.indexOf(input, bytes) >= 0)

    // endregion Methods
}
