package com.prateekmahendrakar.metadatawiper.wipe

import android.app.Application
import android.graphics.Bitmap
import android.net.Uri
import androidx.exifinterface.media.ExifInterface
import com.prateekmahendrakar.metadatawiper.FakeDocumentsProvider
import com.prateekmahendrakar.metadatawiper.Fixtures
import com.prateekmahendrakar.metadatawiper.ShadowStreamingDescriptor
import com.prateekmahendrakar.metadatawiper.metadata.FileFormat
import com.prateekmahendrakar.metadatawiper.metadata.FormatHandler
import com.prateekmahendrakar.metadatawiper.metadata.FormatHandlerRegistry
import com.prateekmahendrakar.metadatawiper.metadata.InspectionResult
import com.prateekmahendrakar.metadatawiper.metadata.MalformedFileException
import com.prateekmahendrakar.metadatawiper.metadata.MetadataCategory
import com.prateekmahendrakar.metadatawiper.metadata.MetadataItem
import com.prateekmahendrakar.metadatawiper.metadata.MetadataWarning
import com.prateekmahendrakar.metadatawiper.metadata.MetadataWarningKind
import com.prateekmahendrakar.metadatawiper.metadata.StripOptions
import com.prateekmahendrakar.metadatawiper.metadata.StripReport
import com.prateekmahendrakar.metadatawiper.metadata.UnsupportedFileException
import com.prateekmahendrakar.metadatawiper.metadata.UnsupportedReason
import com.prateekmahendrakar.metadatawiper.metadata.jpeg.JpegHandler
import com.prateekmahendrakar.metadatawiper.metadata.movie.IsoMediaHandler
import com.prateekmahendrakar.metadatawiper.metadata.pdf.PdfHandler
import com.prateekmahendrakar.metadatawiper.metadata.png.PngHandler
import com.prateekmahendrakar.metadatawiper.storage.DocumentStore
import com.prateekmahendrakar.metadatawiper.storage.DocumentVersion
import com.prateekmahendrakar.metadatawiper.storage.RecoveryStore
import com.prateekmahendrakar.metadatawiper.storage.TempFileStore
import com.prateekmahendrakar.metadatawiper.storage.WipeJournal
import com.prateekmahendrakar.metadatawiper.verify.DecodeVerifier
import com.prateekmahendrakar.metadatawiper.verify.MediaDecodeVerifier
import com.prateekmahendrakar.metadatawiper.verify.PdfVerifier
import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertThrows
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode
import java.io.ByteArrayOutputStream
import java.io.File
import java.io.OutputStream
import java.nio.channels.FileChannel
import kotlin.coroutines.cancellation.CancellationException

@RunWith(RobolectricTestRunner::class)
@Config(shadows = [ShadowStreamingDescriptor::class])
@GraphicsMode(GraphicsMode.Mode.NATIVE)
class WipeFilesUseCaseTest {

    // region State

    @get:Rule
    val folder = TemporaryFolder()

    private val application: Application = RuntimeEnvironment.getApplication()
    private val documentStore = DocumentStore(application.contentResolver)

    private lateinit var provider: FakeDocumentsProvider
    private lateinit var documents: File
    private lateinit var cache: File
    private lateinit var filesDir: File
    private lateinit var work: File
    private lateinit var pendingWrites: PendingWrites

    private var freeSpace = Long.MAX_VALUE
    private var reserves = true

    private val tempFiles
        get() = File(cache, "wipe").listFiles().orEmpty()

    private val keptCopies
        get() = File(filesDir, "recovery").listFiles().orEmpty()

    private val gps = MetadataItem(MetadataCategory.Location, "GPS")

    // endregion State

    // region Methods

    @Before
    fun setUp() {
        documents = folder.newFolder("documents")
        cache = folder.newFolder("cache")
        filesDir = folder.newFolder("files")
        work = folder.newFolder("work")
        provider = FakeDocumentsProvider.install(documents)
        pendingWrites = PendingWrites(documentStore, WipeJournal(filesDir), RecoveryStore(filesDir))
    }

    // region Inspection

    @Test
    fun inspectionReadsAPhotoAndItsExif() {
        val [file, localCopy] = useCase().inspect(document("jpeg-camera.jpg"), id = 7)

        assertEquals(7L, file.id)
        assertEquals("jpeg-camera.jpg", file.displayName)
        assertEquals(FileFormat.Jpeg, file.format)
        assertEquals(Fixtures.bytes("jpeg-camera.jpg").size.toLong(), file.byteSize)
        assertTrue(file.canBeCleaned)
        assertTrue(file.hasRemovableMetadata(StripOptions()))
        assertTrue(file.metadataGroups.isNotEmpty())
        assertNull(localCopy)
    }

    // ExifInterface throws NumberFormatException for this file, which must only cost the detail table.
    @Test
    fun aPhotoExifInterfaceCantReadIsStillInspected() {
        val photo = Fixtures.copy("jpeg-camera.jpg", documents, "two-compressions.jpg")
        ExifInterface(photo).apply {
            setAttribute(ExifInterface.TAG_COMPRESSION, "1,2")
            saveAttributes()
        }
        val [file, _] = useCase().inspect(FakeDocumentsProvider.uriFor("two-compressions.jpg"), id = 0)

        assertEquals(FileFormat.Jpeg, file.format)
        assertTrue(file.canBeCleaned)
        assertTrue(file.hasRemovableMetadata(StripOptions()))
    }

    @Test
    fun aCloudFileIsDownloadedOnceAndTheCopyHandedBack() {
        provider.servesStreams = true
        val uri = document("jpeg-camera.jpg")
        val phases = mutableListOf<WipePhase>()
        val [file, localCopy] = useCase().inspect(uri, id = 0, WipeMonitor(onProgress = { phase, _ -> phases += phase }))

        assertTrue(file.canBeCleaned)
        assertEquals(listOf(WipePhase.Reading), phases.distinct())
        assertNotNull(localCopy)
        assertArrayEquals(Fixtures.bytes("jpeg-camera.jpg"), localCopy!!.file.readBytes())
        assertEquals(documentStore.version(uri), localCopy.version)
    }

    @Test
    fun cancelingADownloadDeletesIt() {
        provider.servesStreams = true

        assertThrows(CancellationException::class.java) {
            useCase().inspect(document("jpeg-camera.jpg"), id = 0, WipeMonitor(isCanceled = { true }))
        }
        assertTrue(tempFiles.isEmpty())
    }

    @Test
    fun aFileWithoutAHandlerSaysWhy() {
        val text = documentNamed("notes.txt", "not a photo".toByteArray())
        val png = document("png-metadata.png")
        val useCase = useCase(listOf(JpegHandler()))

        val unknown = useCase.inspect(text, id = 0).file
        val notYet = useCase.inspect(png, id = 1).file

        assertEquals(FileFormat.Unknown, unknown.format)
        assertEquals(UnsupportedReason.UnknownFormat, unknown.unsupportedReason)
        assertFalse(unknown.canBeCleaned)
        assertEquals(FileFormat.Png, notYet.format)
        assertEquals(UnsupportedReason.NotYetSupported, notYet.unsupportedReason)
    }

    @Test
    fun aFileTheHandlerRefusesSaysWhy() {
        val file = useCase().inspect(document("pdf-encrypted.pdf"), id = 0).file

        assertEquals(FileFormat.Pdf, file.format)
        assertEquals(UnsupportedReason.Encrypted, file.unsupportedReason)
        assertFalse(file.canBeCleaned)
    }

    @Test
    fun aDamagedFileHasNoInspectionAndNoReason() {
        val file = useCase().inspect(damagedJpeg(), id = 0).file

        assertEquals(FileFormat.Jpeg, file.format)
        assertFalse(file.canBeCleaned)
        assertNull(file.unsupportedReason)
    }

    @Test
    fun aFileThatCannotBeOpenedIsUnknown() {
        val uri = document("jpeg-camera.jpg")
        provider.failsOpening = true
        val [file, localCopy] = useCase().inspect(uri, id = 3)

        assertEquals(3L, file.id)
        assertEquals("jpeg-camera.jpg", file.displayName)
        assertEquals(FileFormat.Unknown, file.format)
        assertEquals(0L, file.byteSize)
        assertNull(localCopy)
    }

    @Test
    fun aProviderThatCannotBeQueriedStillGivesTheFile() {
        val uri = document("jpeg-camera.jpg")
        provider.failsQuerying = true
        val useCase = useCase()

        assertEquals("", useCase.displayName(uri))
        assertTrue(useCase.inspect(uri, id = 0).file.canBeCleaned)
    }

    @Test
    fun anUnknownVersionCountsAsChanged() {
        val uri = document("jpeg-camera.jpg")
        val useCase = useCase()
        val version = documentStore.version(uri)

        assertTrue(useCase.isUnchanged(uri, version))
        assertFalse(useCase.isUnchanged(uri, DocumentVersion(size = null, lastModified = null)))

        File(documents, "jpeg-camera.jpg").appendBytes(byteArrayOf(0))
        assertFalse(useCase.isUnchanged(uri, version))

        provider.failsQuerying = true
        assertFalse(useCase.isUnchanged(uri, version))
    }

    // endregion Inspection

    // region Cleaning

    @Test
    fun cleansAPhotoAndReportsEveryPhase() {
        val phases = mutableListOf<WipePhase>()
        val output = File(work, "clean.jpg")
        val result = wipe(inspected("jpeg-camera.jpg"), LocalFileDestination(output), WipeMonitor(onProgress = { phase, _ -> phases += phase }))

        assertTrue("$result", result is CleanedResult)
        assertFalse((result as CleanedResult).decodeCheckSkipped)
        assertTrue(result.report.removed.any { it.category == MetadataCategory.Location })
        assertEquals(listOf(WipePhase.Stripping, WipePhase.Verifying), phases.distinct())
        assertTrue(remainingItems(output).none { it.category == MetadataCategory.Location })
        assertTrue(tempFiles.isEmpty())
    }

    // A rename can't create the folder it moves into, so the cleaned file is copied there instead.
    @Test
    fun aCleanedFileItCantMoveIsCopied() {
        val output = File(work, "shared/clean.jpg")
        val result = wipe(inspected("jpeg-camera.jpg"), LocalFileDestination(output))

        assertTrue("$result", result is CleanedResult)
        assertTrue(remainingItems(output).none { it.category == MetadataCategory.Location })
        assertTrue(tempFiles.isEmpty())
    }

    @Test
    fun aVideoTheMediaFrameworkCannotReadIsCleanedWithoutADecodeCheck() {
        val result = wipe(inspected("mp4-android.mp4"), LocalFileDestination(File(work, "clean.mp4")))

        assertTrue("$result", result is CleanedResult)
        assertTrue((result as CleanedResult).decodeCheckSkipped)
    }

    @Test
    fun aDocumentWithoutAPageCountIsCleanedWithoutADecodeCheck() {
        val real = PdfHandler()
        val handler = ScriptedHandler(real, inspectOriginal = { real.inspect(it).copy(pageCount = null) })
        val result = wipe(inspected("pdf-info-revised.pdf"), LocalFileDestination(File(work, "clean.pdf")), handlers = listOf(handler))

        assertTrue("$result", result is CleanedResult)
        assertTrue((result as CleanedResult).decodeCheckSkipped)
    }

    @Test
    fun theDownloadFromInspectionIsReadInsteadOfTheSource() {
        provider.servesStreams = true
        val [file, localCopy] = useCase().inspect(document("jpeg-camera.jpg"), id = 0)
        provider.failsOpening = true

        val result = wipe(file, LocalFileDestination(File(work, "clean.jpg")), localCopy = localCopy!!.file)

        assertTrue("$result", result is CleanedResult)
        assertTrue(localCopy.file.exists())
    }

    @Test
    fun aDownloadTheSystemClearedIsDownloadedAgainAndDeleted() {
        provider.servesStreams = true
        val [file, localCopy] = useCase().inspect(document("jpeg-camera.jpg"), id = 0)
        localCopy!!.file.delete()

        val result = wipe(file, LocalFileDestination(File(work, "clean.jpg")), localCopy = localCopy.file)

        assertTrue("$result", result is CleanedResult)
        assertTrue(tempFiles.isEmpty())
    }

    @Test
    fun aFileWithNothingToRemoveIsSharedAsItIs() {
        val output = File(work, "shared.jpg")
        val result = wipe(inspected("jpeg-clean.jpg"), LocalFileDestination(output))

        assertEquals(NothingToRemoveResult(), result)
        assertArrayEquals(Fixtures.bytes("jpeg-clean.jpg"), output.readBytes())
    }

    @Test
    fun aFileWithNothingToRemoveKeepsItsWarnings() {
        val warnings = listOf(MetadataWarning(MetadataWarningKind.VideoStreamNotChecked, listOf("jpeg")))
        val handler = ScriptedHandler(JpegHandler(), inspectOriginal = { InspectionResult(FileFormat.Jpeg, emptyList(), warnings) })

        assertEquals(NothingToRemoveResult(warnings), wipeWith(handler))
    }

    @Test
    fun aFileWithNothingToRemoveIsSharedFromItsDownload() {
        provider.servesStreams = true
        val [file, localCopy] = useCase().inspect(document("jpeg-clean.jpg"), id = 0)
        val output = File(work, "shared.jpg")
        provider.failsOpening = true

        val result = wipe(file, LocalFileDestination(output), localCopy = localCopy!!.file)

        assertEquals(NothingToRemoveResult(), result)
        assertArrayEquals(Fixtures.bytes("jpeg-clean.jpg"), output.readBytes())
    }

    @Test
    fun cancelingWhileSharingAnUntouchedFileDeletesTheCopy() {
        // The first check is the one before the file is read, so the second is the copy's first write.
        var checks = 0
        val output = File(work, "shared.jpg")
        val result = wipe(inspected("jpeg-clean.jpg"), LocalFileDestination(output), WipeMonitor(isCanceled = { ++checks > 1 }))

        assertEquals(FailedResult(WipeFailure.Canceled), result)
        assertFalse(output.exists())
    }

    @Test
    fun aCopyForSharingThatCannotBeWrittenFails() {
        val output = File(work, "missing/shared.jpg")
        val result = wipe(inspected("jpeg-clean.jpg"), LocalFileDestination(output))

        assertEquals(FailedResult(WipeFailure.WriteFailed), result)
        assertFalse(output.exists())
    }

    @Test
    fun aFileThatIsNotCleanedLeavesNoCopyToShare() {
        val output = File(work, "shared.txt").apply { writeText("left from before") }
        val result = wipe(inspected("notes.txt", "not a photo".toByteArray()), LocalFileDestination(output))

        assertEquals(UnsupportedResult(FileFormat.Unknown, UnsupportedReason.UnknownFormat), result)
        assertFalse(output.exists())
    }

    // endregion Cleaning

    // region Failures

    @Test
    fun cancelingBeforeStartingDoesNoWork() {
        val output = File(work, "clean.jpg")
        val result = wipe(inspected("jpeg-camera.jpg"), LocalFileDestination(output), WipeMonitor(isCanceled = { true }))

        assertEquals(FailedResult(WipeFailure.Canceled), result)
        assertFalse(output.exists())
    }

    @Test
    fun lowSpaceFailsWithTheSizeNeeded() {
        val file = inspected("jpeg-camera.jpg")
        freeSpace = 1

        assertEquals(FailedResult(WipeFailure.InsufficientSpace, WipeSpace.neededFor(file.format.kind, file.byteSize)),
                     wipe(file, LocalFileDestination(File(work, "clean.jpg"))))
        assertTrue(tempFiles.isEmpty())
    }

    @Test
    fun spaceTheSystemCannotFreeFailsToo() {
        val file = inspected("jpeg-camera.jpg")
        reserves = false

        val result = wipe(file, LocalFileDestination(File(work, "clean.jpg")))

        assertEquals(WipeFailure.InsufficientSpace, (result as FailedResult).failure)
    }

    @Test
    fun aDamagedFileFails() {
        val uri = damagedJpeg()
        val file = useCase().inspect(uri, id = 0).file

        assertEquals(FailedResult(WipeFailure.Malformed), wipe(file, LocalFileDestination(File(work, "clean.jpg"))))
    }

    @Test
    fun aFileThatCannotBeReadFails() {
        val file = inspected("jpeg-camera.jpg")
        provider.failsOpening = true

        assertEquals(FailedResult(WipeFailure.Unreadable), wipe(file, LocalFileDestination(File(work, "clean.jpg"))))
    }

    @Test
    fun aHandlerThatThrowsFailsUnexpectedly() {
        val handler = ScriptedHandler(JpegHandler(), inspectOriginal = { throw IllegalStateException("Bug") })

        assertEquals(FailedResult(WipeFailure.Unexpected), wipe(inspected("jpeg-camera.jpg"), LocalFileDestination(File(work, "clean.jpg")), handlers = listOf(handler)))
    }

    @Test
    fun aFileTheHandlerRefusesWhileCleaningIsUnsupported() {
        val handler = ScriptedHandler(JpegHandler(), inspectOriginal = { throw UnsupportedFileException(UnsupportedReason.InStreamMetadata, "In stream") })
        val result = wipe(inspected("jpeg-camera.jpg"), LocalFileDestination(File(work, "clean.jpg")), handlers = listOf(handler))

        assertEquals(UnsupportedResult(FileFormat.Jpeg, UnsupportedReason.InStreamMetadata), result)
    }

    @Test
    fun aFormatWithoutAHandlerIsUnsupported() {
        val result = wipe(inspected("png-metadata.png"), LocalFileDestination(File(work, "clean.png")), handlers = listOf(JpegHandler()))

        assertEquals(UnsupportedResult(FileFormat.Png, UnsupportedReason.NotYetSupported), result)
    }

    @Test
    fun anEmptyOutputIsInvalid() {
        assertEquals(FailedResult(WipeFailure.InvalidOutput), wipeWith(ScriptedHandler(JpegHandler(), stripTo = { _, _, _ -> report() })))
    }

    @Test
    fun anOutputLargerThanTheOriginalIsInvalid() {
        val handler = ScriptedHandler(JpegHandler(), stripTo = { input, output, _ ->
            output.write(ByteArray(input.size().toInt() + 1))
            report()
        })

        assertEquals(FailedResult(WipeFailure.InvalidOutput), wipeWith(handler))
    }

    @Test
    fun anOutputTheHandlerCannotReadAgainIsInvalid() {
        val damaged = ScriptedHandler(JpegHandler(), inspectCleaned = { throw MalformedFileException("Damaged") })
        val refused = ScriptedHandler(JpegHandler(), inspectCleaned = { throw UnsupportedFileException(UnsupportedReason.Encrypted, "Encrypted") })

        assertEquals(FailedResult(WipeFailure.InvalidOutput), wipeWith(damaged))
        assertEquals(FailedResult(WipeFailure.InvalidOutput), wipeWith(refused))
    }

    @Test
    fun metadataFoundInTheOutputFailsTheWipe() {
        val handler = ScriptedHandler(JpegHandler(), inspectCleaned = { InspectionResult(FileFormat.Jpeg, listOf(gps)) })

        assertEquals(FailedResult(WipeFailure.MetadataRemained), wipeWith(handler))
    }

    @Test
    fun anOutputThatDecodesToAnotherImageFails() {
        val smaller = ByteArrayOutputStream().also { Bitmap.createBitmap(8, 8, Bitmap.Config.ARGB_8888).compress(Bitmap.CompressFormat.JPEG, 90, it) }
                                             .toByteArray()
        val handler = ScriptedHandler(JpegHandler(),
                                      stripTo = { _, output, _ ->
                                          output.write(smaller)
                                          report()
                                      },
                                      inspectCleaned = { InspectionResult(FileFormat.Jpeg, emptyList()) })

        assertEquals(FailedResult(WipeFailure.DecodeFailed), wipeWith(handler))
    }

    // endregion Failures

    // region Destinations

    @Test
    fun aSavedCopyFillsTheDocumentThePickerCreated() {
        val target = documentNamed("saved.jpg", ByteArray(0))
        val result = wipe(inspected("jpeg-camera.jpg"), DocumentDestination(target))

        assertTrue("$result", result is CleanedResult)
        assertTrue(remainingItems(File(documents, "saved.jpg")).none { it.category == MetadataCategory.Location })
        assertTrue(pendingWrites.entries().isEmpty())
        assertTrue(application.contentResolver.persistedUriPermissions.isEmpty())
    }

    @Test
    fun aSaveThatFailsDeletesTheDocumentThePickerCreated() {
        val target = documentNamed("saved.txt", ByteArray(0))
        val result = wipe(inspected("notes.txt", "not a photo".toByteArray()), DocumentDestination(target))

        assertTrue("$result", result is UnsupportedResult)
        assertEquals(listOf("saved.txt"), provider.deleted)
        assertTrue(pendingWrites.entries().isEmpty())
    }

    @Test
    fun aSaveWhoseWriteFailsDeletesTheDocument() {
        val file = inspected("jpeg-camera.jpg")
        val target = documentNamed("saved.jpg", ByteArray(0))
        provider.failsWrites = true

        assertEquals(FailedResult(WipeFailure.WriteFailed), wipe(file, DocumentDestination(target)))
        assertEquals(listOf("saved.jpg"), provider.deleted)
        assertTrue(pendingWrites.entries().isEmpty())
    }

    @Test
    fun aCopySavedToAFolderIsCreatedThere() {
        val result = wipe(inspected("jpeg-camera.jpg"), FolderDestination(FakeDocumentsProvider.folderTreeUri(), "clean.jpg"))

        assertTrue("$result", result is CleanedResult)
        assertTrue(remainingItems(File(documents, "clean.jpg")).none { it.category == MetadataCategory.Location })
        assertTrue(pendingWrites.entries().isEmpty())
    }

    @Test
    fun aFolderThatCreatesNothingFailsTheWrite() {
        val file = inspected("jpeg-camera.jpg")
        provider.failsCreating = true

        assertEquals(FailedResult(WipeFailure.WriteFailed), wipe(file, FolderDestination(FakeDocumentsProvider.folderTreeUri(), "clean.jpg")))
    }

    @Test
    fun aFolderCopyWhoseWriteFailsIsDeleted() {
        val file = inspected("jpeg-camera.jpg")
        provider.failsWrites = true

        assertEquals(FailedResult(WipeFailure.WriteFailed), wipe(file, FolderDestination(FakeDocumentsProvider.folderTreeUri(), "clean.jpg")))
        assertEquals(listOf("clean.jpg"), provider.deleted)
        assertTrue(pendingWrites.entries().isEmpty())
    }

    @Test
    fun aFolderCopyThatCannotBeJournaledIsDeleted() {
        val file = inspected("jpeg-camera.jpg")
        File(filesDir, "journal").writeText("a file where the directory should be")

        assertEquals(FailedResult(WipeFailure.WriteFailed), wipe(file, FolderDestination(FakeDocumentsProvider.folderTreeUri(), "clean.jpg")))
        assertEquals(listOf("clean.jpg"), provider.deleted)
    }

    @Test
    fun anOverwriteReplacesTheOriginalAndLeavesNothingBehind() {
        val uri = document("jpeg-camera.jpg")
        val useCase = useCase()
        val result = useCase.wipe(useCase.inspect(uri, id = 0).file, OverwriteDestination, StripOptions(), WipeMonitor())

        assertTrue("$result", result is CleanedResult)
        assertFalse(useCase.inspect(uri, id = 0).file.hasRemovableMetadata(StripOptions()))
        assertTrue(pendingWrites.entries().isEmpty())
        assertTrue(keptCopies.isEmpty())
        assertTrue(application.contentResolver.persistedUriPermissions.isEmpty())
    }

    @Test
    fun cancelCannotInterruptAnOverwrite() {
        val uri = document("jpeg-camera.jpg")
        var isCanceled = false
        val monitor = WipeMonitor(isCanceled = { isCanceled }, onProgress = { phase, _ -> isCanceled = phase == WipePhase.Writing })
        val useCase = useCase()
        val result = useCase.wipe(useCase.inspect(uri, id = 0).file, OverwriteDestination, StripOptions(), monitor)

        assertTrue("$result", result is CleanedResult)
        assertFalse(useCase.inspect(uri, id = 0).file.hasRemovableMetadata(StripOptions()))
    }

    @Test
    fun anOverwriteThatCannotOpenTheOriginalLeavesItUntouched() {
        provider.servesStreams = true
        val [file, localCopy] = useCase().inspect(document("jpeg-camera.jpg"), id = 0)
        provider.failsOpening = true

        val result = wipe(file, OverwriteDestination, localCopy = localCopy!!.file)

        assertEquals(FailedResult(WipeFailure.WriteFailed), result)
        assertArrayEquals(Fixtures.bytes("jpeg-camera.jpg"), File(documents, "jpeg-camera.jpg").readBytes())
        assertTrue(pendingWrites.entries().isEmpty())
        assertTrue(keptCopies.isEmpty())
    }

    @Test
    fun anOverwriteThatBreaksOffKeepsTheCleanedCopy() {
        val file = inspected("jpeg-camera.jpg")
        provider.failsWrites = true

        assertEquals(FailedResult(WipeFailure.WriteFailed), wipe(file, OverwriteDestination))

        val [entry] = pendingWrites.unfinishedReplacements()
        assertEquals(file.uri.toString(), entry.targetUri)
        assertEquals("image/jpeg", entry.mimeType)
        assertTrue(File(entry.keptCopy!!).isFile)
    }

    // endregion Destinations

    private fun useCase(handlers: List<FormatHandler> = listOf(JpegHandler(), PngHandler(), IsoMediaHandler(FileFormat.Mp4), PdfHandler())): WipeFilesUseCase {
        return WipeFilesUseCase(documentStore,
                                TempFileStore(cache, { freeSpace }, { reserves }),
                                pendingWrites,
                                DecodeVerifier(),
                                MediaDecodeVerifier(),
                                PdfVerifier(),
                                FormatHandlerRegistry(handlers))
    }

    private fun wipe(file: SelectedFile,
                     destination: WipeDestination,
                     monitor: WipeMonitor = WipeMonitor(),
                     localCopy: File? = null,
                     handlers: List<FormatHandler>? = null): WipeResult {
        val useCase = if (handlers == null) useCase() else useCase(handlers)
        return useCase.wipe(file, destination, StripOptions(), monitor, localCopy)
    }

    private fun wipeWith(handler: ScriptedHandler): WipeResult = wipe(inspected("jpeg-camera.jpg"), LocalFileDestination(File(work, "clean.jpg")), handlers = listOf(handler))

    private fun document(fixture: String): Uri {
        Fixtures.copy(fixture, documents)
        return FakeDocumentsProvider.uriFor(fixture)
    }

    private fun documentNamed(name: String,
                              bytes: ByteArray): Uri {
        File(documents, name).writeBytes(bytes)
        return FakeDocumentsProvider.uriFor(name)
    }

    // An APP1 segment that claims more bytes than the file has.
    private fun damagedJpeg(): Uri = documentNamed("damaged.jpg", byteArrayOf(0xFF.toByte(), 0xD8.toByte(), 0xFF.toByte(), 0xE1.toByte(), 0x7F, 0x00, 0x45, 0x78))

    private fun inspected(fixture: String): SelectedFile = useCase().inspect(document(fixture), id = 0).file

    private fun inspected(name: String,
                          bytes: ByteArray): SelectedFile = useCase().inspect(documentNamed(name, bytes), id = 0).file

    private fun remainingItems(file: File): List<MetadataItem> = FileChannel.open(file.toPath()).use { JpegHandler().inspect(it) }.items

    private fun report(): StripReport = StripReport(removed = listOf(gps), kept = emptyList(), warnings = emptyList())

    // endregion Methods
}
