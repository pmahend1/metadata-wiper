package com.prateekmahendrakar.metadatawiper.metadata.pdf

import com.prateekmahendrakar.metadatawiper.metadata.HandlerHarness
import com.prateekmahendrakar.metadatawiper.metadata.MalformedFileException
import com.prateekmahendrakar.metadatawiper.metadata.MetadataCategory
import com.prateekmahendrakar.metadatawiper.metadata.MetadataLabel
import com.prateekmahendrakar.metadatawiper.metadata.UnsupportedFileException
import com.prateekmahendrakar.metadatawiper.metadata.UnsupportedReason
import com.prateekmahendrakar.metadatawiper.metadata.io.ByteArrayChannel
import com.prateekmahendrakar.metadatawiper.metadata.pdf.PdfTestBytes.contains
import org.apache.pdfbox.Loader
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertThrows
import org.junit.Assert.assertTrue
import org.junit.Test
import kotlin.random.Random

// The qpdf and exiftool fixtures from scripts/generate-pdf-fixtures.ps1, checked against PDFBox as an independent reader.
class PdfFixtureTest {

    // region State

    private val handler = PdfHandler()
    private val harness = HandlerHarness(handler)
    private val readableFixtures = listOf("pdf-info-revised.pdf", "pdf-objstm.pdf", "pdf-linearized.pdf")
    private val encryptedFixtures = listOf("pdf-encrypted.pdf", "pdf-owner-only.pdf")

    // endregion State

    // region Methods

    @Test
    fun agreesWithPdfBoxOnPagesAndAuthor() {
        for (name in readableFixtures) {
            val bytes = harness.fixture(name)
            val inspection = handler.inspectDocument(ByteArrayChannel(bytes))
            Loader.loadPDF(bytes).use {
                assertEquals(name, it.numberOfPages, inspection.pageCount)
                assertEquals(name, it.numberOfPages, handler.inspect(ByteArrayChannel(bytes)).pageCount)
                harness.assertHas(inspection.items, MetadataCategory.People, MetadataLabel.AUTHOR, it.documentInformation.author)
            }
            assertFalse(name, inspection.reconstructed)
        }
    }

    // exiftool's update replaced the Author, but the first revision still says Alice: the reason PDFs need a full rewrite.
    @Test
    fun reportsTheRevisionThatStillNamesAlice() {
        val bytes = harness.fixture("pdf-info-revised.pdf")
        assertTrue(contains(bytes, "Alice Example"))

        val inspection = handler.inspectDocument(ByteArrayChannel(bytes))
        assertEquals(2, inspection.revisionCount)
        assertEquals(MetadataLabel.EARLIER_VERSIONS, inspection.items.first().label)
        assertEquals("1", inspection.items.first().detail)
        harness.assertHas(inspection.items, MetadataCategory.Other, MetadataLabel.XMP, "1")
        assertFalse(inspection.items.any { it.detail == "Alice Example" })
        assertEquals(listOf("Bob"), inspection.items.filter { it.category == MetadataCategory.People }.map { it.detail }.distinct())
    }

    @Test
    fun readsInfoFromAnObjectStream() {
        val items = harness.inspect(harness.fixture("pdf-objstm.pdf")).items
        harness.assertHas(items, MetadataCategory.Software, MetadataLabel.PRODUCER, "Fixture PDF Library 2.0")
        harness.assertHas(items, MetadataCategory.DateTime, MetadataLabel.CREATION_TIME, "2026-09-12T10:30:00+02:00")
        assertFalse(items.any { it.label == MetadataLabel.EARLIER_VERSIONS })
    }

    // A linearized file has two xref sections and two `%%EOF`s, but it was saved once.
    @Test
    fun aLinearizedFileIsOneVersion() {
        val inspection = handler.inspectDocument(ByteArrayChannel(harness.fixture("pdf-linearized.pdf")))
        assertEquals(1, inspection.revisionCount)
        assertEquals(2, inspection.pageCount)
    }

    @Test
    fun refusesEncryptedFixtures() {
        for (name in encryptedFixtures) {
            val exception = assertThrows(name, UnsupportedFileException::class.java) { harness.inspect(harness.fixture(name)) }
            assertEquals(name, UnsupportedReason.Encrypted, exception.reason)
        }
        // An owner password alone still encrypts every string, which is why it's refused too.
        Loader.loadPDF(harness.fixture("pdf-owner-only.pdf")).use { assertTrue(it.isEncrypted) }
    }

    /*
     * Cuts and damaged bytes must end in a result or one of the two expected exceptions, never
     * another exception, a hang or a runaway allocation. A truncated PDF can often still be
     * read by reconstruction, so a result is fine.
     */
    @Test
    fun survivesTruncationAndCorruption() {
        val random = Random(42)
        val samples = readableFixtures.map { harness.fixture(it) } +
                      PdfSamples.document().build("/Root ${PdfSamples.CATALOG} 0 R", PdfTestLayout.ObjectStreams)
        val started = System.nanoTime()
        for (bytes in samples) {
            repeat(150) {
                inspectDamaged(bytes.copyOf(random.nextInt(bytes.size)))
                val corrupted = bytes.copyOf()
                repeat(4) { corrupted[random.nextInt(corrupted.size)] = random.nextInt(256).toByte() }
                inspectDamaged(corrupted)
            }
        }
        assertTrue(System.nanoTime() - started < 60_000_000_000L)
    }

    private fun inspectDamaged(bytes: ByteArray) {
        try {
            handler.inspectDocument(ByteArrayChannel(bytes))
        } catch (_: MalformedFileException) {
        } catch (_: UnsupportedFileException) {
        }
    }

    // endregion Methods
}
