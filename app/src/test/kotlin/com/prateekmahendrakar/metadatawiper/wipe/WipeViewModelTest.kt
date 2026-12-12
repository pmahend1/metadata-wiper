package com.prateekmahendrakar.metadatawiper.wipe

import android.app.Application
import android.net.Uri
import androidx.lifecycle.ViewModelProvider
import androidx.lifecycle.ViewModelProvider.AndroidViewModelFactory.Companion.APPLICATION_KEY
import androidx.lifecycle.ViewModelStore
import androidx.lifecycle.viewmodel.MutableCreationExtras
import androidx.lifecycle.viewmodel.initializer
import androidx.lifecycle.viewmodel.viewModelFactory
import com.prateekmahendrakar.metadatawiper.FakeDocumentsProvider
import com.prateekmahendrakar.metadatawiper.Fixtures
import com.prateekmahendrakar.metadatawiper.ShadowFileProvider
import com.prateekmahendrakar.metadatawiper.ShadowStorageSpace
import com.prateekmahendrakar.metadatawiper.ShadowStreamingDescriptor
import com.prateekmahendrakar.metadatawiper.metadata.FormatHandlerRegistry
import com.prateekmahendrakar.metadatawiper.metadata.StripOptions
import com.prateekmahendrakar.metadatawiper.metadata.jpeg.JpegHandler
import com.prateekmahendrakar.metadatawiper.metadata.png.PngHandler
import com.prateekmahendrakar.metadatawiper.model.PrivacySettings
import com.prateekmahendrakar.metadatawiper.storage.DocumentStore
import com.prateekmahendrakar.metadatawiper.storage.RecoveryStore
import com.prateekmahendrakar.metadatawiper.storage.SharedFileStore
import com.prateekmahendrakar.metadatawiper.storage.TempFileStore
import com.prateekmahendrakar.metadatawiper.storage.WipeJournal
import com.prateekmahendrakar.metadatawiper.verify.DecodeVerifier
import com.prateekmahendrakar.metadatawiper.verify.MediaDecodeVerifier
import com.prateekmahendrakar.metadatawiper.verify.PdfVerifier
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.withTimeout
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertNull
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
import java.io.File
import java.util.concurrent.atomic.AtomicInteger

@RunWith(RobolectricTestRunner::class)
@Config(shadows = [ShadowStreamingDescriptor::class, ShadowStorageSpace::class, ShadowFileProvider::class],
        instrumentedPackages = ["androidx.core.content"])
@GraphicsMode(GraphicsMode.Mode.NATIVE)
class WipeViewModelTest {

    // region State

    @get:Rule
    val folder = TemporaryFolder()

    private val application: Application = RuntimeEnvironment.getApplication()
    private val documentStore = DocumentStore(application.contentResolver)
    private val settings = PrivacySettings()

    private lateinit var provider: FakeDocumentsProvider
    private lateinit var documents: File
    private lateinit var pendingWrites: PendingWrites

    private var freeSpace = Long.MAX_VALUE

    private val tempFiles
        get() = File(application.cacheDir, "wipe").listFiles().orEmpty()

    private val sharedFiles
        get() = File(application.cacheDir, "shared").walk().filter { it.isFile }.toList()

    // endregion State

    // region Methods

    @Before
    fun setUp() {
        documents = folder.newFolder("documents")
        val filesDir = folder.newFolder("files")
        provider = FakeDocumentsProvider.install(documents)
        pendingWrites = PendingWrites(documentStore, WipeJournal(filesDir), RecoveryStore(filesDir))
        File(application.cacheDir, "wipe").deleteRecursively()
        File(application.cacheDir, "shared").deleteRecursively()
    }

    @After
    fun tearDown() {
        ShadowStorageSpace.reset()
    }

    // region Selection

    @Test
    fun pickedFilesAreInspectedAndCanBeOverwritten() {
        freeSpace = 123_456
        val viewModel = viewModel()
        viewModel.select(listOf(document("jpeg-camera.jpg"), document("png-metadata.png")))
        val state = viewModel.awaitIdle()

        assertEquals(listOf("jpeg-camera.jpg", "png-metadata.png"), state.files.map { it.displayName })
        assertNotEquals(state.files[0].id, state.files[1].id)
        assertTrue(state.canOverwrite)
        assertNull(state.loading)
        assertEquals(123_456L, state.freeSpace)
    }

    @Test
    fun sharedFilesCannotBeOverwritten() {
        val viewModel = viewModel()
        viewModel.selectShared(listOf(document("jpeg-camera.jpg")))

        assertFalse(viewModel.awaitIdle().canOverwrite)
    }

    @Test
    fun pickingNothingChangesNothing() {
        val viewModel = viewModel()
        viewModel.select(emptyList())
        viewModel.add(emptyList())

        assertEquals(WipeUiState(), viewModel.uiState.value)
    }

    @Test
    fun addingKeepsTheSelectionAndSkipsFilesAlreadyThere() {
        val photo = document("jpeg-camera.jpg")
        val viewModel = viewModel()
        viewModel.selectShared(listOf(photo))
        viewModel.awaitIdle()

        viewModel.add(listOf(photo, document("png-metadata.png")))
        val state = viewModel.awaitIdle()
        viewModel.add(listOf(photo))

        assertEquals(listOf("jpeg-camera.jpg", "png-metadata.png"), viewModel.uiState.value.files.map { it.displayName })
        assertFalse(state.canOverwrite)
    }

    @Test
    fun theSameFilePickedTwiceIsRemovedOneAtATime() {
        val photo = document("jpeg-camera.jpg")
        val viewModel = viewModel()
        viewModel.select(listOf(photo, photo))
        val [first, second] = viewModel.awaitIdle().files

        viewModel.remove(first)

        assertEquals(listOf(second.id), viewModel.uiState.value.files.map { it.id })
    }

    @Test
    fun cancelingWhileLoadingKeepsWhatWasSelectedBefore() {
        val viewModel = viewModel()
        viewModel.select(listOf(document("jpeg-camera.jpg")))
        viewModel.awaitIdle()
        provider.onOpen = { viewModel.cancel() }

        viewModel.add(listOf(document("png-metadata.png")))
        viewModel.awaitIdle()
        viewModel.select(listOf(document("png-metadata.png")))
        val state = viewModel.awaitIdle()

        assertEquals(listOf("jpeg-camera.jpg"), state.files.map { it.displayName })
        assertFalse(state.isCanceling)
        assertNull(state.loading)
    }

    @Test
    fun clearingEmptiesTheScreen() {
        val viewModel = viewModel()
        viewModel.select(listOf(document("jpeg-camera.jpg")))
        viewModel.awaitIdle()

        viewModel.clear()

        assertEquals(WipeUiState(), viewModel.uiState.value)
    }

    @Test
    fun removingAndClearingWaitUntilTheWorkIsDone() {
        val viewModel = viewModel()
        viewModel.select(listOf(document("jpeg-camera.jpg")))
        val [file] = viewModel.awaitIdle().files
        provider.onOpen = {
            viewModel.remove(file)
            viewModel.clear()
            viewModel.select(listOf(document("png-metadata.png")))
        }

        viewModel.overwriteOriginals(settings)
        val state = viewModel.awaitIdle()

        assertEquals(listOf(file), state.results.map { it.file })
        assertEquals(WipeAction.Replaced, state.lastAction)
    }

    // endregion Selection

    // region Actions

    @Test
    fun anOverwriteCleansTheOriginalAndOffersTheBackupTip() {
        val photo = document("jpeg-camera.jpg")
        val viewModel = viewModel()
        viewModel.select(listOf(photo))
        viewModel.awaitIdle()

        viewModel.overwriteOriginals(settings)
        val state = viewModel.awaitIdle()

        assertTrue(state.results.single().result is CleanedResult)
        assertEquals(WipeAction.Replaced, state.lastAction)
        assertTrue(state.files.isEmpty())
        assertTrue(state.showsBackupTip)
        assertNull(state.progress)
        assertFalse(hasRemovableMetadata(photo))
    }

    @Test
    fun aFileThatFailsStaysSelectedToRetry() {
        val viewModel = viewModel()
        viewModel.select(listOf(document("jpeg-camera.jpg")))
        val selected = viewModel.awaitIdle().files
        provider.failsOpening = true

        viewModel.overwriteOriginals(settings)
        val state = viewModel.awaitIdle()

        assertEquals(FailedResult(WipeFailure.Unreadable), state.results.single().result)
        assertEquals(selected, state.files)
        assertFalse(state.showsBackupTip)
    }

    @Test
    fun aCopySavedAsANewDocumentFillsIt() {
        val target = documentNamed("saved.jpg")
        val viewModel = viewModel()
        viewModel.select(listOf(document("jpeg-camera.jpg")))
        viewModel.awaitIdle()

        viewModel.saveTo(target, settings)
        val state = viewModel.awaitIdle()

        assertTrue(state.results.single().result is CleanedResult)
        assertEquals(WipeAction.Saved, state.lastAction)
        assertFalse(hasRemovableMetadata(target))
    }

    @Test
    fun copiesSavedToAFolderGetCleanedNames() {
        val viewModel = viewModel()
        viewModel.select(listOf(document("jpeg-camera.jpg")))
        viewModel.awaitIdle()

        viewModel.saveToFolder(FakeDocumentsProvider.folderTreeUri(), settings)
        viewModel.awaitIdle()

        assertTrue(File(documents, "jpeg-camera_cleaned.jpg").length() > 0)
    }

    @Test
    fun sharingOffersCleanedFilesAndFilesWithNothingToRemove() {
        val viewModel = viewModel()
        viewModel.select(listOf(document("jpeg-camera.jpg"), document("jpeg-clean.jpg"), documentNamed("notes.txt")))
        viewModel.awaitIdle()

        viewModel.share(settings)
        val state = viewModel.awaitIdle()
        val share = checkNotNull(state.pendingShare)

        assertEquals(WipeAction.Shared, state.lastAction)
        assertEquals(2, share.uris.size)
        assertTrue(share.uris.all { it.authority == "${application.packageName}.fileprovider" })
        assertEquals("image/jpeg", share.mimeType)
        assertEquals(2, sharedFiles.size)

        viewModel.onShareLaunched()

        assertNull(viewModel.uiState.value.pendingShare)
    }

    @Test
    fun sharingOnlyFilesThatCannotBeCleanedOffersNothing() {
        val viewModel = viewModel()
        viewModel.select(listOf(documentNamed("notes.txt")))
        viewModel.awaitIdle()

        viewModel.share(settings)
        val state = viewModel.awaitIdle()

        assertNull(state.pendingShare)
        assertEquals(WipeAction.Shared, state.lastAction)
    }

    @Test
    fun cancelingAShareSendsNothing() {
        val viewModel = viewModel()
        viewModel.select(listOf(document("jpeg-camera.jpg"), document("png-metadata.png")))
        viewModel.awaitIdle()
        provider.onOpen = { viewModel.cancel() }

        viewModel.share(settings)
        val state = viewModel.awaitIdle()

        assertNull(state.pendingShare)
        assertNull(state.lastAction)
        assertTrue(sharedFiles.isEmpty())
    }

    @Test
    fun savedResultsCanBeSharedAfterward() {
        val viewModel = viewModel()
        viewModel.select(listOf(document("jpeg-camera.jpg")))
        viewModel.awaitIdle()
        viewModel.saveTo(documentNamed("saved.jpg"), settings)
        viewModel.awaitIdle()

        viewModel.shareCleaned(settings)
        val state = viewModel.awaitIdle()

        assertEquals(1, checkNotNull(state.pendingShare).uris.size)
        assertEquals(WipeAction.Saved, state.lastAction)
    }

    // endregion Actions

    // region Cloud copies

    @Test
    fun aCloudFileIsDownloadedOnceAndItsCopyDroppedWithIt() {
        provider.servesStreams = true
        val viewModel = viewModel()
        viewModel.select(listOf(document("jpeg-camera.jpg")))
        viewModel.awaitIdle()
        val opens = AtomicInteger()
        provider.onOpen = { opens.incrementAndGet() }

        assertEquals(1, tempFiles.size)

        viewModel.share(settings)
        viewModel.awaitIdle()

        assertEquals(0, opens.get())
        assertEquals(1, tempFiles.size)

        viewModel.clear()

        assertTrue(tempFiles.isEmpty())
    }

    @Test
    fun aRemovedCloudFileLosesItsCopy() {
        provider.servesStreams = true
        val viewModel = viewModel()
        viewModel.select(listOf(document("jpeg-camera.jpg")))
        val [file] = viewModel.awaitIdle().files

        viewModel.remove(file)

        assertTrue(tempFiles.isEmpty())
    }

    @Test
    fun aCloudFileThatChangedIsDownloadedAgainBeforeAnOverwrite() {
        provider.servesStreams = true
        val photo = document("jpeg-camera.jpg")
        val viewModel = viewModel()
        viewModel.select(listOf(photo))
        viewModel.awaitIdle()
        File(documents, "jpeg-camera.jpg").setLastModified(1_000)
        val opens = AtomicInteger()
        provider.onOpen = { opens.incrementAndGet() }

        viewModel.overwriteOriginals(settings)
        val state = viewModel.awaitIdle()

        assertTrue(state.results.single().result is CleanedResult)
        assertTrue(opens.get() >= 2)
        assertFalse(hasRemovableMetadata(photo))
    }

    // Only the version check opens the file; the cleaned bytes come from the download.
    @Test
    fun anUnchangedCloudFileIsOverwrittenFromItsDownload() {
        provider.servesStreams = true
        val photo = document("jpeg-camera.jpg")
        val viewModel = viewModel()
        viewModel.select(listOf(photo))
        viewModel.awaitIdle()
        val opens = AtomicInteger()
        provider.onOpen = { opens.incrementAndGet() }

        viewModel.overwriteOriginals(settings)
        val state = viewModel.awaitIdle()

        assertTrue(state.results.single().result is CleanedResult)
        assertEquals(1, opens.get())
        assertFalse(hasRemovableMetadata(photo))
    }

    @Test
    fun copiesAreDroppedWhenSpaceRunsShort() {
        provider.servesStreams = true
        freeSpace = 1
        val viewModel = viewModel()
        viewModel.select(listOf(document("jpeg-camera.jpg"), document("png-metadata.png")))
        viewModel.awaitIdle()

        assertTrue(tempFiles.isEmpty())
    }

    @Test
    fun copiesAreDeletedWhenTheScreenGoesAway() {
        provider.servesStreams = true
        val store = ViewModelStore()
        val viewModel = ViewModelProvider.create(store, viewModelFactory { initializer { viewModel() } })[WipeViewModel::class.java]
        viewModel.select(listOf(document("jpeg-camera.jpg")))
        viewModel.awaitIdle()

        store.clear()

        assertTrue(tempFiles.isEmpty())
    }

    // endregion Cloud copies

    // region Recovery

    @Test
    fun anInterruptedReplacementIsFinishedOnLaunch() {
        val photo = document("jpeg-camera.jpg")
        pendingWrites.startReplacement(photo, "jpeg-camera.jpg", "image/jpeg", folder.newFile().apply { writeBytes(Fixtures.bytes("jpeg-clean.jpg")) })

        val viewModel = viewModel()
        viewModel.select(listOf(photo))
        viewModel.awaitIdle()
        val recovery = viewModel.recoveryState.value

        assertEquals(listOf(RecoveryNotice(RecoveryNoticeKind.Finished, "jpeg-camera.jpg")), recovery.notices)
        assertTrue(recovery.unfinishedReplacements.isEmpty())
        assertNull(recovery.progress)

        viewModel.dismissNotice(recovery.notices.single())

        assertFalse(viewModel.recoveryState.value.hasContent)
    }

    @Test
    fun aKeptCopyCanBeSavedElsewhereOrDiscarded() {
        val viewModel = viewModel()
        viewModel.select(listOf(document("jpeg-camera.jpg")))
        viewModel.awaitIdle()
        provider.failsWrites = true
        viewModel.overwriteOriginals(settings)
        viewModel.awaitIdle()
        val [entry] = viewModel.recoveryState.value.unfinishedReplacements

        viewModel.saveKeptCopy(entry, documentNamed("first try.jpg"))
        viewModel.awaitIdle()

        assertEquals(listOf(RecoveryNotice(RecoveryNoticeKind.SaveFailed, "jpeg-camera.jpg")), viewModel.recoveryState.value.notices)
        assertEquals(listOf(entry), viewModel.recoveryState.value.unfinishedReplacements)

        provider.failsWrites = false
        viewModel.saveKeptCopy(entry, documentNamed("second try.jpg"))
        viewModel.awaitIdle()

        assertEquals(RecoveryNotice(RecoveryNoticeKind.Saved, "jpeg-camera.jpg"), viewModel.recoveryState.value.notices.last())
        assertTrue(viewModel.recoveryState.value.unfinishedReplacements.isEmpty())
        assertFalse(hasRemovableMetadata(FakeDocumentsProvider.uriFor("second try.jpg")))
    }

    @Test
    fun aDiscardedKeptCopyIsGone() {
        val viewModel = viewModel()
        viewModel.select(listOf(document("jpeg-camera.jpg")))
        viewModel.awaitIdle()
        provider.failsWrites = true
        viewModel.overwriteOriginals(settings)
        viewModel.awaitIdle()

        viewModel.discardKeptCopy(viewModel.recoveryState.value.unfinishedReplacements.single())
        viewModel.awaitIdle()

        assertTrue(viewModel.recoveryState.value.unfinishedReplacements.isEmpty())
        assertTrue(pendingWrites.entries().isEmpty())
    }

    // endregion Recovery

    @Test
    fun theFactoryBuildsAWorkingViewModel() {
        ShadowStorageSpace.allocatableBytes = 987_654_321
        val store = ViewModelStore()
        val extras = MutableCreationExtras().apply { set(APPLICATION_KEY, application) }
        val viewModel = ViewModelProvider.create(store, WipeViewModel.Factory, extras)[WipeViewModel::class.java]

        viewModel.select(listOf(document("jpeg-camera.jpg")))
        val state = viewModel.awaitIdle()

        assertEquals(1, state.files.size)
        assertEquals(987_654_321L, state.freeSpace)
        store.clear()
    }

    private fun viewModel(): WipeViewModel {
        val tempFileStore = TempFileStore(application.cacheDir, { freeSpace })
        val useCase = WipeFilesUseCase(documentStore,
                                       tempFileStore,
                                       pendingWrites,
                                       DecodeVerifier(),
                                       MediaDecodeVerifier(),
                                       PdfVerifier(),
                                       FormatHandlerRegistry(listOf(JpegHandler(), PngHandler())))
        return WipeViewModel(useCase, RecoverWritesUseCase(documentStore, pendingWrites), tempFileStore, SharedFileStore(application))
    }

    // Work runs on Dispatchers.IO, and isBusy is set before it starts, so this waits for the latest action.
    private fun WipeViewModel.awaitIdle(): WipeUiState = runBlocking { withTimeout(10_000) { uiState.first { it.isBusy == false } } }

    private fun document(fixture: String): Uri {
        Fixtures.copy(fixture, documents)
        return FakeDocumentsProvider.uriFor(fixture)
    }

    private fun documentNamed(name: String): Uri {
        File(documents, name).writeText("not a photo")
        return FakeDocumentsProvider.uriFor(name)
    }

    private fun hasRemovableMetadata(uri: Uri): Boolean {
        val useCase = WipeFilesUseCase(documentStore,
                                       TempFileStore(folder.newFolder(), { Long.MAX_VALUE }),
                                       pendingWrites,
                                       DecodeVerifier(),
                                       MediaDecodeVerifier(),
                                       PdfVerifier(),
                                       FormatHandlerRegistry(listOf(JpegHandler())))
        return useCase.inspect(uri, id = 0).file.hasRemovableMetadata(StripOptions())
    }

    // endregion Methods
}
