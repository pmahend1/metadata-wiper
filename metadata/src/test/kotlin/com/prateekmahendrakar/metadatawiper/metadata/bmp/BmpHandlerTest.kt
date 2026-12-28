package com.prateekmahendrakar.metadatawiper.metadata.bmp

import com.prateekmahendrakar.metadatawiper.metadata.HandlerHarness
import com.prateekmahendrakar.metadatawiper.metadata.MalformedFileException
import com.prateekmahendrakar.metadatawiper.metadata.MetadataCategory
import com.prateekmahendrakar.metadatawiper.metadata.MetadataItem
import com.prateekmahendrakar.metadatawiper.metadata.MetadataLabel
import com.prateekmahendrakar.metadatawiper.metadata.StripOptions
import com.prateekmahendrakar.metadatawiper.metadata.StripReport
import com.prateekmahendrakar.metadatawiper.metadata.UnsupportedFileException
import com.prateekmahendrakar.metadatawiper.metadata.UnsupportedReason
import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Assert.assertThrows
import org.junit.Assert.assertTrue
import org.junit.Test
import java.nio.ByteBuffer
import java.nio.ByteOrder

class BmpHandlerTest {

    private val harness = HandlerHarness(BmpHandler())

    private val fixtureNames = listOf("bmp-linked-profile.bmp", "bmp-plain.bmp")

    // Offsets into bmp-linked-profile.bmp, which the fixture script builds by hand.
    private companion object {
        const val CS_TYPE_POSITION = 70
        const val PROFILE_DATA_POSITION = 126
        const val PROFILE_START = 154
        const val PROFILE_LENGTH = 42
        const val LCS_SRGB = 0x73524742
        const val PROFILE_EMBEDDED = 0x4D424544
    }

    @Test
    fun inspectFindsLinkedProfilePath() {
        val items = harness.inspect(harness.fixture("bmp-linked-profile.bmp")).items
        assertEquals(listOf(MetadataItem(MetadataCategory.People,
                                         "Linked color profile path",
                                         "C:\\Users\\JaneFixture\\Profiles\\fixture.icc",
                                         PROFILE_LENGTH.toLong())),
                     items)
    }

    @Test
    fun inspectFindsNothingInPlainFile() {
        assertEquals(emptyList<MetadataItem>(), harness.inspect(harness.fixture("bmp-plain.bmp")).items)
    }

    @Test
    fun stripLeavesOnlyKeptCategoriesInEveryFixture() {
        for (name in fixtureNames) {
            harness.assertOnlyKeptCategoriesRemain(name, harness.strip(harness.fixture(name)).first)
        }
    }

    @Test
    fun stripIsIdempotent() {
        for (name in fixtureNames) {
            val once = harness.strip(harness.fixture(name)).first
            assertArrayEquals(name, once, harness.strip(once).first)
        }
    }

    @Test
    fun stripLeavesPlainFileUnchanged() {
        val input = harness.fixture("bmp-plain.bmp")
        val [output, report] = harness.strip(input)
        assertArrayEquals(input, output)
        assertEquals(StripReport(emptyList(), emptyList(), emptyList()), report)
    }

    @Test
    fun stripBlanksLinkedPathInPlace() {
        val input = harness.fixture("bmp-linked-profile.bmp")
        val [output, report] = harness.strip(input)

        val expected = input.copyOf()
        littleEndian(LCS_SRGB).copyInto(expected, CS_TYPE_POSITION)
        expected.fill(0, PROFILE_START, PROFILE_START + PROFILE_LENGTH)
        assertArrayEquals(expected, output)
        assertEquals(listOf(MetadataCategory.People), report.removed.map { it.category })
    }

    @Test
    fun keepsOrRemovesEmbeddedProfileByOption() {
        val input = harness.fixture("bmp-linked-profile.bmp").copyOf()
        littleEndian(PROFILE_EMBEDDED).copyInto(input, CS_TYPE_POSITION)
        assertEquals(listOf(MetadataItem(MetadataCategory.ColorProfile, "ICC profile", byteSize = PROFILE_LENGTH.toLong())),
                     harness.inspect(input).items)

        val [kept, keptReport] = harness.strip(input, StripOptions(keepColorProfile = true))
        assertArrayEquals(input, kept)
        assertEquals(listOf(MetadataCategory.ColorProfile), keptReport.kept.map { it.category })

        val [removed, removedReport] = harness.strip(input, StripOptions(keepColorProfile = false))
        assertEquals(emptyList<MetadataItem>(), harness.inspect(removed).items)
        assertEquals(listOf(MetadataCategory.ColorProfile), removedReport.removed.map { it.category })
    }

    @Test
    fun rejectsProfileOutsideFile() {
        val input = harness.fixture("bmp-linked-profile.bmp").copyOf()
        littleEndian(input.size).copyInto(input, PROFILE_DATA_POSITION)
        assertThrows(MalformedFileException::class.java) { harness.inspect(input) }
    }

    @Test
    fun rejectsEveryTruncation() {
        for (name in fixtureNames) {
            val input = harness.fixture(name)
            harness.assertRejectsEveryTruncation(name, input, input.size)
        }
    }

    // Headers older than V5 have no color profile, so these files are copied unchanged.
    @Test
    fun copiesFilesWithOlderHeadersUnchanged() {
        val cases = mapOf("core header" to bmp(core(width = 2, height = 2, bitsPerPixel = 24), pixels = 16),
                          "info header" to bmp(info(width = 2, height = -2, bitsPerPixel = 24), pixels = 16),
                          "run-length encoded" to bmp(info(width = 2, height = 2, bitsPerPixel = 8, compression = 1, imageSize = 6), pixels = 6))
        for ([name, input] in cases) {
            assertEquals(name, emptyList<MetadataItem>(), harness.inspect(input).items)
            assertArrayEquals(name, input, harness.strip(input).first)
        }
    }

    @Test
    fun cutsDataAfterTheImage() {
        val images = mapOf("plain" to harness.fixture("bmp-plain.bmp"),
                           "linked profile" to harness.fixture("bmp-linked-profile.bmp"),
                           "core header" to bmp(core(width = 2, height = 2, bitsPerPixel = 24), pixels = 16),
                           "run-length encoded" to bmp(info(width = 2, height = 2, bitsPerPixel = 8, compression = 1, imageSize = 6), pixels = 6))
        val trailer = "sixteen bytes ok".toByteArray()
        for ([name, image] in images) {
            // As a tool that also updates the header's file size would leave it.
            val input = image + trailer
            littleEndian(input.size).copyInto(input, 2)

            val [output, report] = harness.strip(input)
            assertTrue(name, MetadataItem(MetadataCategory.EmbeddedMedia, MetadataLabel.TRAILING_DATA, byteSize = 16) in report.removed)
            assertArrayEquals(name, harness.strip(image).first, output)
            assertArrayEquals(name, output, harness.strip(output).first)
        }
    }

    // Photoshop ends BMP files with two zero bytes.
    @Test
    fun leavesZeroPaddingAfterTheImage() {
        val input = harness.fixture("bmp-plain.bmp") + ByteArray(2)
        assertEquals(emptyList<MetadataItem>(), harness.inspect(input).items)
        assertArrayEquals(input, harness.strip(input).first)
    }

    @Test
    fun refusesCompressedPixelsOfUnknownLength() {
        val input = bmp(info(width = 2, height = 2, bitsPerPixel = 8, compression = 1, imageSize = 0), pixels = 6)
        val error = assertThrows(UnsupportedFileException::class.java) { harness.inspect(input) }
        assertEquals(UnsupportedReason.NotYetSupported, error.reason)
    }

    @Test
    fun rejectsDamagedHeaders() {
        val cases = mapOf("unknown info header size" to bmp(littleEndian(20) + ByteArray(16), pixels = 0),
                          "starts inside its headers" to bmp(info(width = 2, height = 2, bitsPerPixel = 24), pixels = 16, pixelOffset = 20),
                          "invalid dimensions" to bmp(info(width = 0, height = 2, bitsPerPixel = 24), pixels = 16),
                          "BMP has invalid dimensions" to bmp(info(width = 2, height = 0, bitsPerPixel = 24), pixels = 16))
        for ([message, input] in cases) {
            val failure = assertThrows(message, MalformedFileException::class.java) { harness.inspect(input) }
            assertTrue("$message: ${failure.message}", failure.message!!.contains(message))
        }
    }

    private fun core(width: Int,
                     height: Int,
                     bitsPerPixel: Int): ByteArray {
        return littleEndian(12) + littleEndian16(width) + littleEndian16(height) + littleEndian16(1) + littleEndian16(bitsPerPixel)
    }

    private fun info(width: Int,
                     height: Int,
                     bitsPerPixel: Int,
                     compression: Int = 0,
                     imageSize: Int = 0): ByteArray {
        return littleEndian(40) + littleEndian(width) + littleEndian(height) + littleEndian16(1) + littleEndian16(bitsPerPixel) +
               littleEndian(compression) + littleEndian(imageSize) + ByteArray(16)
    }

    // A file header, [header], then [pixels] bytes of pixel data right after it unless [pixelOffset] says otherwise.
    private fun bmp(header: ByteArray,
                    pixels: Int,
                    pixelOffset: Int = 14 + header.size): ByteArray {
        val size = 14 + header.size + pixels
        return "BM".toByteArray() + littleEndian(size) + ByteArray(4) + littleEndian(pixelOffset) + header + ByteArray(pixels) { 0x55 }
    }

    private fun littleEndian16(value: Int): ByteArray = ByteBuffer.allocate(2).order(ByteOrder.LITTLE_ENDIAN).putShort(value.toShort()).array()

    private fun littleEndian(value: Int): ByteArray = ByteBuffer.allocate(4).order(ByteOrder.LITTLE_ENDIAN).putInt(value).array()
}
