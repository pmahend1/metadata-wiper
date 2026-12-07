package com.prateekmahendrakar.metadatawiper.wipe

import android.net.Uri
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import com.prateekmahendrakar.metadatawiper.PipeProvider
import com.prateekmahendrakar.metadatawiper.MediaFixtures
import com.prateekmahendrakar.metadatawiper.metadata.FileFormat
import com.prateekmahendrakar.metadatawiper.metadata.FormatHandlerRegistry
import com.prateekmahendrakar.metadatawiper.metadata.StripOptions
import com.prateekmahendrakar.metadatawiper.metadata.UnsupportedReason
import com.prateekmahendrakar.metadatawiper.metadata.movie.IsoMediaHandler
import com.prateekmahendrakar.metadatawiper.metadata.pdf.PdfHandler
import com.prateekmahendrakar.metadatawiper.storage.DocumentStore
import com.prateekmahendrakar.metadatawiper.storage.RecoveryStore
import com.prateekmahendrakar.metadatawiper.storage.TempFileStore
import com.prateekmahendrakar.metadatawiper.storage.WipeJournal
import com.prateekmahendrakar.metadatawiper.verify.DecodeVerifier
import com.prateekmahendrakar.metadatawiper.verify.MediaDecodeVerifier
import com.prateekmahendrakar.metadatawiper.verify.PdfVerifier
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertThrows
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import java.io.File
import kotlin.coroutines.cancellation.CancellationException

@RunWith(AndroidJUnit4::class)
class WipeFilesUseCaseTest {

    // region State

    private val context = InstrumentationRegistry.getInstrumentation().targetContext
    private val tempDirectory = File(context.cacheDir, "test-wipe")
    private val workDirectory = File(context.cacheDir, "test-work")
    private val tempFiles
        get() = File(tempDirectory, "wipe").listFiles().orEmpty()

    // endregion State

    // region Methods

    @Before
    fun setUp() {
        tempDirectory.mkdirs()
        workDirectory.mkdirs()
    }

    @After
    fun tearDown() {
        tempDirectory.deleteRecursively()
        workDirectory.deleteRecursively()
    }

    @Test
    fun cleansAVideoAndReportsEveryPhase() {
        val phases = mutableListOf<WipePhase>()
        val output = File(workDirectory, "clean.mp4")
        val result = wipe(useCase(), selected("mp4-android.mp4"), LocalFileDestination(output), WipeMonitor(onProgress = { phase, _ -> phases += phase }))

        assertTrue("$result", result is CleanedResult)
        assertEquals(false, (result as CleanedResult).decodeCheckSkipped)
        assertTrue(output.length() > 0)
        assertEquals(listOf(WipePhase.Stripping, WipePhase.Verifying), phases.distinct())
        assertTrue(tempFiles.isEmpty())
    }

    @Test
    fun cleansAPdfAndRendersIt() {
        val file = selected("pdf-info-revised.pdf")
        val output = File(workDirectory, "clean.pdf")
        val result = wipe(useCase(), file, LocalFileDestination(output), WipeMonitor())

        assertEquals(2, file.pageCount)
        assertTrue("$result", result is CleanedResult)
        assertEquals(false, (result as CleanedResult).decodeCheckSkipped)
        assertTrue(output.length() > 0)
        assertTrue(tempFiles.isEmpty())
    }

    @Test
    fun cancelingMidStripLeavesNoFiles() {
        // The first check is the one before the strip starts, so the second is the stream's first write.
        var checks = 0
        val output = File(workDirectory, "canceled.mp4")
        val monitor = WipeMonitor(isCanceled = { ++checks > 1 })
        val result = wipe(useCase(), selected("mp4-android.mp4"), LocalFileDestination(output), monitor)

        assertEquals(FailedResult(WipeFailure.Canceled), result)
        assertFalse(output.exists())
        assertTrue(tempFiles.isEmpty())
    }

    @Test
    fun cancelingBeforeStartingDoesNoWork() {
        val output = File(workDirectory, "canceled.mp4")
        val result = wipe(useCase(), selected("mp4-android.mp4"), LocalFileDestination(output), WipeMonitor(isCanceled = { true }))

        assertEquals(FailedResult(WipeFailure.Canceled), result)
        assertFalse(output.exists())
    }

    @Test
    fun lowSpaceFailsBeforeAnyWorkWithTheSizeNeeded() {
        val file = selected("mp4-android.mp4")
        val output = File(workDirectory, "clean.mp4")
        val result = wipe(useCase(freeSpace = 1L), file, LocalFileDestination(output), WipeMonitor())

        assertEquals(FailedResult(WipeFailure.InsufficientSpace, WipeSpace.neededFor(file.format.kind, file.byteSize)), result)
        assertFalse(output.exists())
        assertTrue(tempFiles.isEmpty())
    }

    @Test
    fun cancelCannotInterruptAnOverwrite() {
        val fixture = MediaFixtures.copyToCache("mp4-android.mp4")
        try {
            var isCanceled = false
            val monitor = WipeMonitor(isCanceled = { isCanceled }, onProgress = { phase, _ -> isCanceled = phase == WipePhase.Writing })
            val useCase = useCase()
            val result = useCase.wipe(useCase.inspect(Uri.fromFile(fixture), id = 0), OverwriteDestination, StripOptions(), monitor)

            assertTrue("$result", result is CleanedResult)
            assertEquals(false, useCase.inspect(Uri.fromFile(fixture), id = 0).hasRemovableMetadata(StripOptions()))
        } finally {
            fixture.delete()
        }
    }

    @Test
    fun aFileWithoutAHandlerSaysWhy() {
        val text = File(workDirectory, "notes.txt").apply { writeText("not a video") }
        val file = useCase().inspect(Uri.fromFile(text), id = 0)

        assertEquals(FileFormat.Unknown, file.format)
        assertEquals(UnsupportedReason.UnknownFormat, file.unsupportedReason)
    }

    @Test
    fun readsAFileThatCannotSeekAndReportsProgress() {
        val fractions = mutableListOf<Float?>()
        val file = useCase().inspect(PipeProvider.uriFor("fixtures/mp4-android.mp4"), id = 0, WipeMonitor(onProgress = { phase, fraction ->
            assertEquals(WipePhase.Reading, phase)
            fractions += fraction
        }))

        assertEquals(FileFormat.Mp4, file.format)
        assertTrue(file.hasRemovableMetadata(StripOptions()))
        assertEquals(1f, fractions.last())
        assertTrue(tempFiles.isEmpty())
    }

    @Test
    fun cancelingALongReadStopsAtOnce() {
        var isCanceled = false
        val monitor = WipeMonitor(isCanceled = { isCanceled }, onProgress = { _, fraction -> isCanceled = (fraction ?: 0f) > 0f })
        val started = System.nanoTime()

        assertThrows(CancellationException::class.java) { useCase().inspect(PipeProvider.uriFor("endless"), id = 0, monitor) }
        assertTrue(System.nanoTime() - started < 10_000_000_000L)
        assertTrue(tempFiles.isEmpty())
    }

    @Test
    fun cancelingAWipeWhileReadingStopsAtOnce() {
        val endless = SelectedFile(id = 0,
                                   uri = PipeProvider.uriFor("endless"),
                                   displayName = "endless",
                                   format = FileFormat.Mp4,
                                   byteSize = PipeProvider.ENDLESS_SIZE,
                                   inspection = null,
                                   metadataGroups = emptyList())
        var isCanceled = false
        val monitor = WipeMonitor(isCanceled = { isCanceled }, onProgress = { _, fraction -> isCanceled = (fraction ?: 0f) > 0f })
        val output = File(workDirectory, "canceled.mp4")

        assertEquals(FailedResult(WipeFailure.Canceled), wipe(useCase(), endless, LocalFileDestination(output), monitor))
        assertFalse(output.exists())
        assertTrue(tempFiles.isEmpty())
    }

    private fun selected(name: String): SelectedFile {
        val file = MediaFixtures.copyToCache(name).copyTo(File(workDirectory, name), overwrite = true)
        return useCase().inspect(Uri.fromFile(file), id = 0)
    }

    private fun useCase(freeSpace: Long = Long.MAX_VALUE): WipeFilesUseCase {
        val documentStore = DocumentStore(context.contentResolver)
        return WipeFilesUseCase(documentStore,
                                TempFileStore(tempDirectory, measureFreeSpace = { freeSpace }),
                                PendingWrites(documentStore, WipeJournal(workDirectory), RecoveryStore(workDirectory)),
                                DecodeVerifier(),
                                MediaDecodeVerifier(),
                                PdfVerifier(),
                                FormatHandlerRegistry(listOf(IsoMediaHandler(FileFormat.Mp4), PdfHandler())))
    }

    private fun wipe(useCase: WipeFilesUseCase,
                     file: SelectedFile,
                     destination: WipeDestination,
                     monitor: WipeMonitor): WipeResult = useCase.wipe(file, destination, StripOptions(), monitor)

    // endregion Methods
}
