package com.prateekmahendrakar.metadatawiper.wipe

import android.content.pm.ApplicationInfo
import android.net.Uri
import android.os.storage.StorageManager
import android.util.Log
import androidx.lifecycle.ViewModel
import androidx.lifecycle.ViewModelProvider.AndroidViewModelFactory.Companion.APPLICATION_KEY
import androidx.lifecycle.viewModelScope
import androidx.lifecycle.viewmodel.initializer
import androidx.lifecycle.viewmodel.viewModelFactory
import com.prateekmahendrakar.metadatawiper.metadata.FileFormat
import com.prateekmahendrakar.metadatawiper.metadata.FormatHandlerRegistry
import com.prateekmahendrakar.metadatawiper.metadata.amr.AmrHandler
import com.prateekmahendrakar.metadatawiper.metadata.avi.AviHandler
import com.prateekmahendrakar.metadatawiper.metadata.bmp.BmpHandler
import com.prateekmahendrakar.metadatawiper.metadata.flac.FlacHandler
import com.prateekmahendrakar.metadatawiper.metadata.gif.GifHandler
import com.prateekmahendrakar.metadatawiper.metadata.heif.HeifHandler
import com.prateekmahendrakar.metadatawiper.metadata.jpeg.JpegHandler
import com.prateekmahendrakar.metadatawiper.metadata.matroska.MatroskaHandler
import com.prateekmahendrakar.metadatawiper.metadata.movie.IsoMediaHandler
import com.prateekmahendrakar.metadatawiper.metadata.mpeg.MpegStreamHandler
import com.prateekmahendrakar.metadatawiper.metadata.mpegaudio.MpegAudioHandler
import com.prateekmahendrakar.metadatawiper.metadata.mpeg.TransportStreamHandler
import com.prateekmahendrakar.metadatawiper.metadata.ogg.OggHandler
import com.prateekmahendrakar.metadatawiper.metadata.pdf.PdfHandler
import com.prateekmahendrakar.metadatawiper.metadata.png.PngHandler
import com.prateekmahendrakar.metadatawiper.metadata.wav.WavHandler
import com.prateekmahendrakar.metadatawiper.metadata.webp.WebPHandler
import com.prateekmahendrakar.metadatawiper.model.PrivacySettings
import com.prateekmahendrakar.metadatawiper.share.PendingShare
import com.prateekmahendrakar.metadatawiper.share.ShareMimeType
import com.prateekmahendrakar.metadatawiper.storage.CacheSpace
import com.prateekmahendrakar.metadatawiper.storage.DocumentStore
import com.prateekmahendrakar.metadatawiper.storage.PendingWrite
import com.prateekmahendrakar.metadatawiper.storage.RecoveryStore
import com.prateekmahendrakar.metadatawiper.storage.SharedFileStore
import com.prateekmahendrakar.metadatawiper.storage.TempFileStore
import com.prateekmahendrakar.metadatawiper.storage.WipeJournal
import com.prateekmahendrakar.metadatawiper.verify.DecodeVerifier
import com.prateekmahendrakar.metadatawiper.verify.MediaDecodeVerifier
import com.prateekmahendrakar.metadatawiper.verify.PdfVerifier
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import java.io.File
import java.util.concurrent.atomic.AtomicBoolean
import kotlin.coroutines.cancellation.CancellationException

class WipeViewModel(private val wipeFiles: WipeFilesUseCase,
                    private val recoverWrites: RecoverWritesUseCase,
                    private val tempFileStore: TempFileStore,
                    private val sharedFileStore: SharedFileStore) : ViewModel() {

    // region State

    private val _uiState = MutableStateFlow(WipeUiState())
    val uiState: StateFlow<WipeUiState> = _uiState.asStateFlow()

    private val _recoveryState = MutableStateFlow(RecoveryUiState())
    val recoveryState: StateFlow<RecoveryUiState> = _recoveryState.asStateFlow()

    private val isCancelRequested = AtomicBoolean(false)

    // Files a process kill left half-written are settled, and leftovers cleared, before any new work starts.
    private val startupCleanup: Job = viewModelScope.launch(Dispatchers.IO) {
        recoverInterruptedWrites()
        tempFileStore.clear()
        sharedFileStore.clear()
    }

    companion object {
        private const val TAG = "WipeViewModel"

        val Factory = viewModelFactory {
            initializer {
                val application = checkNotNull(this[APPLICATION_KEY])
                val cacheSpace = CacheSpace(checkNotNull(application.getSystemService(StorageManager::class.java)), application.cacheDir)
                val tempFileStore = TempFileStore(application.cacheDir, cacheSpace::allocatable, cacheSpace::reserve)
                val isDebuggable = (application.applicationInfo.flags and ApplicationInfo.FLAG_DEBUGGABLE) != 0
                val documentStore = DocumentStore(application.contentResolver)
                val pendingWrites = PendingWrites(documentStore, WipeJournal(application.filesDir), RecoveryStore(application.filesDir))
                val useCase = WipeFilesUseCase(documentStore,
                                               tempFileStore,
                                               pendingWrites,
                                               DecodeVerifier(),
                                               MediaDecodeVerifier(logsTimings = isDebuggable),
                                               PdfVerifier(),
                                               FormatHandlerRegistry(listOf(JpegHandler(),
                                                                            PngHandler(),
                                                                            WebPHandler(),
                                                                            HeifHandler(FileFormat.Heif),
                                                                            HeifHandler(FileFormat.Avif),
                                                                            GifHandler(),
                                                                            BmpHandler(),
                                                                            IsoMediaHandler(FileFormat.Mp4),
                                                                            IsoMediaHandler(FileFormat.QuickTime),
                                                                            IsoMediaHandler(FileFormat.ThreeGpp),
                                                                            IsoMediaHandler(FileFormat.M4a),
                                                                            MatroskaHandler(FileFormat.Matroska),
                                                                            MatroskaHandler(FileFormat.WebM),
                                                                            AviHandler(),
                                                                            TransportStreamHandler(),
                                                                            MpegStreamHandler(),
                                                                            MpegAudioHandler(FileFormat.Mp3),
                                                                            MpegAudioHandler(FileFormat.Aac),
                                                                            FlacHandler(),
                                                                            OggHandler(FileFormat.Ogg),
                                                                            OggHandler(FileFormat.Opus),
                                                                            WavHandler(),
                                                                            AmrHandler(FileFormat.Amr),
                                                                            AmrHandler(FileFormat.AmrWb),
                                                                            PdfHandler())))
                WipeViewModel(useCase, RecoverWritesUseCase(documentStore, pendingWrites), tempFileStore, SharedFileStore(application))
            }
        }
    }

    // endregion State

    // region Methods

    fun select(uris: List<Uri>) = select(uris, canOverwrite = true)

    fun selectShared(uris: List<Uri>) = select(uris, canOverwrite = false)

    /* Appends to the current selection, so files from different folders can be cleaned together.
       Files already selected are skipped, and cancelling keeps what was selected before. Overwrite
       stays as it was: picked files can be replaced, but shared ones can't. */
    fun add(uris: List<Uri>) {
        val selected = _uiState.value.files.map { it.uri }.toSet()
        val newUris = uris.filter { (it in selected) == false }
        if (newUris.isEmpty()) {
            return
        }
        runExclusively {
            isCancelRequested.set(false)
            val added = try {
                inspectAll(newUris)
            } catch (_: CancellationException) {
                return@runExclusively
            } finally {
                _uiState.update { it.copy(loading = null) }
            }
            val freeSpace = tempFileStore.freeSpace()
            _uiState.update { it.copy(files = it.files + added, freeSpace = freeSpace) }
        }
    }

    fun overwriteOriginals(settings: PrivacySettings) = wipeAll(settings, WipeAction.Replaced) { _, _ -> OverwriteDestination }

    fun saveTo(documentUri: Uri,
               settings: PrivacySettings) = wipeAll(settings, WipeAction.Saved) { _, _ -> DocumentDestination(documentUri) }

    fun saveToFolder(treeUri: Uri,
                     settings: PrivacySettings) = wipeAll(settings, WipeAction.Saved) { _, file -> FolderDestination(treeUri, outputName(file, settings)) }

    fun share(settings: PrivacySettings) {
        runExclusively {
            val (results, pendingShare) = shareFiles(_uiState.value.files, settings, ::showResult)
            finish(results, if (wasCancelled(results)) null else WipeAction.Shared, pendingShare)
        }
    }

    // Cleans the originals again rather than keeping copies around; the output is the same either way.
    fun shareCleaned(settings: PrivacySettings) {
        runExclusively {
            val files = _uiState.value.results.filter { it.result is CleanedResult || it.result is NothingToRemoveResult }
                                              .map { it.file }
            val (_, pendingShare) = shareFiles(files, settings) { }
            _uiState.update { it.copy(pendingShare = pendingShare) }
        }
    }

    /* By identity, because a file shared in twice is selected twice under the same URI and equal
       fields. Not by position: a second tap that lands before the grid recomposes still carries the
       old index, which by then points at the next file. */
    fun remove(file: SelectedFile) {
        if (_uiState.value.isBusy) {
            return
        }
        _uiState.update { state ->
            val index = state.files.indexOfFirst { it === file }
            if (index == -1) state else state.copy(files = state.files.filterIndexed { i, _ -> i != index })
        }
    }

    fun onShareLaunched() {
        _uiState.update { it.copy(pendingShare = null) }
    }

    fun saveKeptCopy(entry: PendingWrite,
                     documentUri: Uri) {
        runExclusively {
            val isSaved = try {
                recoverWrites.saveKeptCopy(entry, documentUri) { fraction ->
                    _recoveryState.update { it.copy(progress = RecoveryProgress(entry.displayName, fraction, isReplacing = false)) }
                }
            } finally {
                _recoveryState.update { it.copy(progress = null) }
            }
            val notice = RecoveryNotice(if (isSaved) RecoveryNoticeKind.Saved else RecoveryNoticeKind.SaveFailed, entry.displayName)
            _recoveryState.update { it.copy(notices = it.notices + notice, unfinishedReplacements = recoverWrites.unfinishedReplacements()) }
        }
    }

    fun discardKeptCopy(entry: PendingWrite) {
        runExclusively {
            recoverWrites.discard(entry)
            _recoveryState.update { it.copy(unfinishedReplacements = recoverWrites.unfinishedReplacements()) }
        }
    }

    fun dismissNotice(notice: RecoveryNotice) {
        _recoveryState.update { it.copy(notices = it.notices - notice) }
    }

    fun cancel() {
        isCancelRequested.set(true)
        _uiState.update { it.copy(isCancelling = true) }
    }

    fun clear() {
        if (_uiState.value.isBusy) {
            return
        }
        _uiState.update { WipeUiState() }
    }

    // A wipe's thread blocks on file I/O and never sees the scope's cancellation by itself.
    override fun onCleared() {
        isCancelRequested.set(true)
    }

    private fun select(uris: List<Uri>,
                       canOverwrite: Boolean) {
        if (uris.isEmpty()) {
            return
        }
        runExclusively {
            isCancelRequested.set(false)
            val files = try {
                inspectAll(uris)
            } catch (_: CancellationException) {
                return@runExclusively
            } finally {
                _uiState.update { it.copy(loading = null) }
            }
            val freeSpace = tempFileStore.freeSpace()
            _uiState.update { WipeUiState(files = files, canOverwrite = canOverwrite, isBusy = it.isBusy, freeSpace = freeSpace) }
        }
    }

    private fun inspectAll(uris: List<Uri>): List<SelectedFile> {
        val fileName = if (uris.size == 1) wipeFiles.displayName(uris.first()) else ""
        _uiState.update { it.copy(loading = LoadingProgress(uris.size, fileName, fraction = null, isDownloading = false)) }
        // Stays set for the rest of the batch once a file needs copying, so the hint doesn't flicker.
        var isDownloading = false
        return uris.mapIndexed { index, uri ->
            val show = { fraction: Float? ->
                val overall = if (fraction == null && uris.size == 1) null else (index + (fraction ?: 0f)) / uris.size
                _uiState.update { it.copy(loading = LoadingProgress(uris.size, fileName, overall, isDownloading)) }
            }
            show(if (uris.size == 1) null else 0f)
            // Only a source that has to be copied reports progress; any other file is read in a moment.
            val report = { _: WipePhase, fraction: Float? ->
                isDownloading = true
                show(fraction)
            }
            val file = wipeFiles.inspect(uri, WipeMonitor(isCancelled = { isCancelRequested.get() }, onProgress = report))
            // A file can finish loading after Cancel was tapped; it still mustn't show.
            if (isCancelRequested.get()) {
                throw CancellationException("Loading cancelled")
            }
            file
        }
    }

    private fun wipeAll(settings: PrivacySettings,
                        action: WipeAction,
                        destination: (Int, SelectedFile) -> WipeDestination) {
        runExclusively {
            finish(wipeEach(_uiState.value.files, settings, ::showResult, destination), action, pendingShare = null)
            // A replacement that broke off part-way keeps its cleaned copy for the user to save.
            _recoveryState.update { it.copy(unfinishedReplacements = recoverWrites.unfinishedReplacements()) }
        }
    }

    // A failure here mustn't stop the cache from being cleared; whatever is left is retried next launch.
    private fun recoverInterruptedWrites() {
        val notices = try {
            recoverWrites.recover { entry, fraction ->
                _recoveryState.update { it.copy(progress = RecoveryProgress(entry.displayName, fraction, isReplacing = true)) }
            }
        } catch (e: Exception) {
            Log.w(TAG, "Couldn't recover interrupted writes: ${e.javaClass.simpleName}")
            emptyList()
        }
        _recoveryState.update { it.copy(progress = null, notices = it.notices + notices, unfinishedReplacements = recoverWrites.unfinishedReplacements()) }
    }

    private fun shareFiles(files: List<SelectedFile>,
                           settings: PrivacySettings,
                           onWiped: (FileWipeResult) -> Unit): Pair<List<FileWipeResult>, PendingShare?> {
        sharedFileStore.clear()
        val outputs = files.mapIndexed { index, file -> sharedFileStore.fileFor(index, outputName(file, settings)) }
        val results = wipeEach(files, settings, onWiped) { index, _ -> LocalFileDestination(outputs[index]) }

        // Cancelling means the user no longer wants these sent anywhere.
        if (wasCancelled(results)) {
            sharedFileStore.clear()
            return results to null
        }
        val shared = results.zip(outputs)
                            .filter { (wiped, _) -> wiped.result is CleanedResult || wiped.result is NothingToRemoveResult }
        return results to pendingShareOf(shared)
    }

    private fun wipeEach(files: List<SelectedFile>,
                         settings: PrivacySettings,
                         onWiped: (FileWipeResult) -> Unit,
                         destination: (Int, SelectedFile) -> WipeDestination): List<FileWipeResult> {
        isCancelRequested.set(false)
        return files.mapIndexed { index, file ->
            val target = destination(index, file)
            val report = { phase: WipePhase, fraction: Float? ->
                val progress = WipeProgress(fileIndex = index,
                                            fileCount = files.size,
                                            fileName = file.displayName,
                                            phase = phase,
                                            fraction = fraction,
                                            canCancel = target != OverwriteDestination || phase != WipePhase.Writing)
                _uiState.update { it.copy(progress = progress) }
            }
            report(WipePhase.Stripping, null)
            val monitor = WipeMonitor(isCancelled = { isCancelRequested.get() }, onProgress = report)
            FileWipeResult(file, wipeFiles.wipe(file, target, settings.stripOptions, monitor)).also(onWiped)
        }
    }

    private fun showResult(wiped: FileWipeResult) {
        _uiState.update { it.copy(results = it.results + wiped) }
    }

    private fun wasCancelled(results: List<FileWipeResult>): Boolean {
        return results.any { (it.result as? FailedResult)?.failure == WipeFailure.Cancelled }
    }

    // Failed files stay selected so the user can retry them.
    private fun finish(results: List<FileWipeResult>,
                       action: WipeAction?,
                       pendingShare: PendingShare?) {
        val failedFiles = results.filter { it.result is FailedResult }
                                 .map { it.file }
        _uiState.update { it.copy(files = failedFiles, results = results, lastAction = action, pendingShare = pendingShare) }
    }

    private fun pendingShareOf(shared: List<Pair<FileWipeResult, File>>): PendingShare? {
        if (shared.isEmpty()) {
            return null
        }
        return PendingShare(uris = shared.map { (_, output) -> sharedFileStore.uriFor(output) },
                            mimeType = ShareMimeType.commonTo(shared.map { (wiped, _) -> wiped.file.format.mimeType }))
    }

    private fun outputName(file: SelectedFile,
                           settings: PrivacySettings): String {
        return CleanedFileName.forOutput(file.displayName, file.format, settings.randomizeFileNames)
    }

    private fun runExclusively(work: () -> Unit) {
        if (_uiState.value.isBusy) {
            return
        }
        _uiState.update { it.copy(isBusy = true) }
        viewModelScope.launch(Dispatchers.IO) {
            try {
                startupCleanup.join()
                work()
            } finally {
                _uiState.update { it.copy(isBusy = false, progress = null, isCancelling = false) }
            }
        }
    }

    // endregion Methods
}
