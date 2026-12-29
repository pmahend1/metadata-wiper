package com.prateekmahendrakar.metadatawiper.wipe

import android.net.Uri
import android.util.Log
import com.prateekmahendrakar.metadatawiper.exif.ExifDetailReader
import com.prateekmahendrakar.metadatawiper.metadata.FileFormat
import com.prateekmahendrakar.metadatawiper.metadata.FormatDetector
import com.prateekmahendrakar.metadatawiper.metadata.FormatHandler
import com.prateekmahendrakar.metadatawiper.metadata.FormatHandlerRegistry
import com.prateekmahendrakar.metadatawiper.metadata.InspectionResult
import com.prateekmahendrakar.metadatawiper.metadata.MalformedFileException
import com.prateekmahendrakar.metadatawiper.metadata.MediaKind
import com.prateekmahendrakar.metadatawiper.metadata.MetadataCategory
import com.prateekmahendrakar.metadatawiper.metadata.StripOptions
import com.prateekmahendrakar.metadatawiper.metadata.StripReport
import com.prateekmahendrakar.metadatawiper.metadata.UnsupportedFileException
import com.prateekmahendrakar.metadatawiper.metadata.UnsupportedReason
import com.prateekmahendrakar.metadatawiper.storage.DocumentStore
import com.prateekmahendrakar.metadatawiper.storage.DocumentVersion
import com.prateekmahendrakar.metadatawiper.storage.PendingWrite
import com.prateekmahendrakar.metadatawiper.storage.TempFileStore
import com.prateekmahendrakar.metadatawiper.verify.DecodeCheck
import com.prateekmahendrakar.metadatawiper.verify.DecodeVerifier
import com.prateekmahendrakar.metadatawiper.verify.MediaDecodeVerifier
import com.prateekmahendrakar.metadatawiper.verify.PdfVerifier
import java.io.File
import java.io.FileInputStream
import java.io.IOException
import java.io.OutputStream
import java.nio.channels.Channels
import java.nio.channels.FileChannel
import java.nio.channels.SeekableByteChannel
import java.nio.file.NoSuchFileException
import kotlin.coroutines.cancellation.CancellationException

/*
 * Detect → inspect → strip → verify → write, one file at a time. Blocking: callers run it on
 * an I/O dispatcher. Nothing reaches the destination until the stripped temp copy has been
 * verified, and every temp file is deleted before a call returns, whatever the outcome. Two
 * exceptions: inspection hands a cloud file's download to the caller, so cleaning can read it
 * again, and a replacement that broke off part-way keeps its cleaned copy for recovery.
 */
class WipeFilesUseCase(private val documentStore: DocumentStore,
                       private val tempFileStore: TempFileStore,
                       private val pendingWrites: PendingWrites,
                       private val decodeVerifier: DecodeVerifier,
                       private val mediaDecodeVerifier: MediaDecodeVerifier,
                       private val pdfVerifier: PdfVerifier,
                       private val handlers: FormatHandlerRegistry) {

    // region State

    private companion object {
        const val TAG = "WipeFilesUseCase"

        // Room for a minimal EXIF in any container: JPEG APP1 is 36 bytes, PNG eXIf 38, WebP EXIF 34.
        const val MINIMAL_EXIF_ALLOWANCE = 64L
        const val COPY_BUFFER_SIZE = 1024 * 1024
    }

    // endregion State

    // region Methods

    fun displayName(uri: Uri): String {
        return try {
            documentStore.displayName(uri).orEmpty()
        } catch (_: Exception) {
            ""
        }
    }

    // Throws CancellationException when the monitor cancels; anything else gives an uncleanable file.
    fun inspect(uri: Uri,
                id: Long,
                monitor: WipeMonitor = WipeMonitor()): InspectedFile {
        val displayName = displayName(uri)
        // Read before the download starts, so a change made while it runs still shows as one later.
        val version = try {
            documentStore.version(uri)
        } catch (_: Exception) {
            DocumentVersion(size = null, lastModified = null)
        }
        return try {
            val [file, download] = readKeepingDownload(uri, version.size ?: 0L, monitor) { source ->
                val input = CancellableChannel(source, monitor.isCanceled)
                val format = FormatDetector.detect(input)
                val handler = handlers.handlerFor(format)
                var unsupportedReason = if (handler == null) reasonWithoutHandler(format) else null
                val inspection = try {
                    inspectOrNull(handler, input)
                } catch (e: UnsupportedFileException) {
                    unsupportedReason = e.reason
                    null
                }
                val groups = MetadataGrouping.of(inspection?.items.orEmpty(), readExifDetails(format, input))
                SelectedFile(id = id,
                             uri = uri,
                             displayName = displayName,
                             format = format,
                             byteSize = input.size(),
                             inspection = inspection,
                             metadataGroups = groups,
                             unsupportedReason = unsupportedReason)
            }
            InspectedFile(file, download?.let { LocalCopy(it, version) })
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            Log.w(TAG, "Couldn't read a selected file: ${e.javaClass.simpleName}")
            InspectedFile(SelectedFile(id = id,
                                       uri = uri,
                                       displayName = displayName,
                                       format = FileFormat.Unknown,
                                       byteSize = 0,
                                       inspection = null,
                                       metadataGroups = emptyList()),
                          localCopy = null)
        }
    }

    // A failed query, or a provider that reports neither size nor date, counts as a change.
    fun isUnchanged(uri: Uri,
                    version: DocumentVersion): Boolean {
        if (version.isKnown == false) {
            return false
        }
        return try {
            documentStore.version(uri) == version
        } catch (_: Exception) {
            false
        }
    }

    // localCopy is read instead of the source when given, and left for the caller to delete.
    fun wipe(file: SelectedFile,
             destination: WipeDestination,
             options: StripOptions,
             monitor: WipeMonitor,
             localCopy: File? = null): WipeResult {
        var created: PendingWrite? = null
        val result = try {
            if (destination is DocumentDestination) {
                // The picker has already created this document, so a kill from here on would leave it empty.
                created = pendingWrites.startCreatedDocument(destination.uri, file.displayName)
            }
            withSource(file, localCopy, monitor) { input -> wipe(file, input, destination, created, options, monitor) }
        } catch (_: CancellationException) {
            FailedResult(WipeFailure.Canceled)
        } catch (e: InsufficientSpaceException) {
            FailedResult(WipeFailure.InsufficientSpace, e.bytesNeeded)
        } catch (_: MalformedFileException) {
            FailedResult(WipeFailure.Malformed)
        } catch (e: IOException) {
            Log.w(TAG, "Couldn't read a file to wipe: ${e.javaClass.simpleName}")
            FailedResult(WipeFailure.Unreadable)
        } catch (e: Exception) {
            Log.w(TAG, "Unexpected failure while wiping: ${e.javaClass.simpleName}")
            FailedResult(WipeFailure.Unexpected)
        }

        // The user created this document for the cleaned copy; an empty one would only mislead them.
        if (destination is DocumentDestination && result !is CleanedResult) {
            documentStore.delete(destination.uri)
        }
        created?.let { pendingWrites.finish(it) }
        if (destination is LocalFileDestination) {
            return completeLocalFile(file, localCopy, destination.file, result, monitor)
        }
        return result
    }

    // Sharing needs every file, so one that's already clean is shared as it is.
    private fun completeLocalFile(source: SelectedFile,
                                  localCopy: File?,
                                  output: File,
                                  result: WipeResult,
                                  monitor: WipeMonitor): WipeResult {
        if (result is CleanedResult) {
            return result
        }
        if (result !is NothingToRemoveResult) {
            output.delete()
            return result
        }
        return try {
            val input = openLocalCopy(localCopy)?.let { Channels.newInputStream(it) } ?: documentStore.openInputStream(source.uri)
            input.use { stream ->
                progressStream(output.outputStream(), source.byteSize, WipePhase.Writing, monitor).use { stream.copyTo(it, COPY_BUFFER_SIZE) }
            }
            result
        } catch (_: CancellationException) {
            output.delete()
            FailedResult(WipeFailure.Canceled)
        } catch (e: Exception) {
            Log.w(TAG, "Couldn't copy a file to share: ${e.javaClass.simpleName}")
            output.delete()
            FailedResult(WipeFailure.WriteFailed)
        }
    }

    private fun wipe(file: SelectedFile,
                     input: SeekableByteChannel,
                     destination: WipeDestination,
                     created: PendingWrite?,
                     options: StripOptions,
                     monitor: WipeMonitor): WipeResult {
        throwIfCanceled(monitor)
        val format = FormatDetector.detect(input)
        val handler = handlers.handlerFor(format) ?: return UnsupportedResult(format, reasonWithoutHandler(format))
        return try {
            clean(file, input, format, handler, destination, created, options, monitor)
        } catch (e: UnsupportedFileException) {
            UnsupportedResult(format, e.reason)
        }
    }

    private fun clean(file: SelectedFile,
                      input: SeekableByteChannel,
                      format: FileFormat,
                      handler: FormatHandler,
                      destination: WipeDestination,
                      created: PendingWrite?,
                      options: StripOptions,
                      monitor: WipeMonitor): WipeResult {
        val inspection = handler.inspect(input)
        if (inspection.items.all { options.keeps(it) }) {
            return NothingToRemoveResult(inspection.warnings)
        }
        requireFreeSpace(format.kind, input.size())

        return tempFileStore.withTempFile { cleaned ->
            val stripped = progressStream(cleaned.outputStream(), input.size(), WipePhase.Stripping, monitor)
            val report = stripped.buffered().use { handler.strip(input, it, options) }
            monitor.onProgress(WipePhase.Verifying, null)
            val result = verify(handler, format, input, inspection, cleaned, report, options)

            // The last chance to stop: a write over the original can't be abandoned part-way.
            throwIfCanceled(monitor)
            if (result is CleanedResult && write(file, cleaned, destination, created, format, monitor) == false) {
                FailedResult(WipeFailure.WriteFailed)
            } else {
                result
            }
        }
    }

    // A non-seekable source is on disk by now, downloaded for this wipe or kept from inspection, so free space allows for it.
    private fun requireFreeSpace(kind: MediaKind,
                                 byteSize: Long) {
        val needed = WipeSpace.neededFor(kind, byteSize)
        if (tempFileStore.freeSpace() < needed || tempFileStore.reserve(needed) == false) {
            throw InsufficientSpaceException(needed)
        }
    }

    private fun throwIfCanceled(monitor: WipeMonitor) {
        if (monitor.isCanceled()) {
            throw CancellationException("Wipe canceled")
        }
    }

    private fun progressStream(output: OutputStream,
                               totalBytes: Long,
                               phase: WipePhase,
                               monitor: WipeMonitor,
                               isCanceled: () -> Boolean = monitor.isCanceled): OutputStream {
        return ProgressOutputStream(output, totalBytes, isCanceled) { monitor.onProgress(phase, it) }
    }

    private fun reasonWithoutHandler(format: FileFormat): UnsupportedReason {
        return if (format == FileFormat.Unknown) UnsupportedReason.UnknownFormat else UnsupportedReason.NotYetSupported
    }

    private fun verify(handler: FormatHandler,
                       format: FileFormat,
                       input: SeekableByteChannel,
                       inspection: InspectionResult,
                       cleaned: File,
                       report: StripReport,
                       options: StripOptions): WipeResult {
        val allowance = if (report.kept.any { it.category == MetadataCategory.Orientation }) MINIMAL_EXIF_ALLOWANCE else 0L
        if (cleaned.length() == 0L || cleaned.length() > WipeSpace.maxOutputSize(format.kind, input.size()) + allowance) {
            return FailedResult(WipeFailure.InvalidOutput)
        }

        val reinspection = try {
            FileChannel.open(cleaned.toPath()).use { handler.inspect(it) }
        } catch (_: MalformedFileException) {
            return FailedResult(WipeFailure.InvalidOutput)
        } catch (_: UnsupportedFileException) {
            return FailedResult(WipeFailure.InvalidOutput)
        }
        if (reinspection.items.any { options.keeps(it) == false }) {
            return FailedResult(WipeFailure.MetadataRemained)
        }

        val decodeCheck = when (format.kind) {
            MediaKind.Video, MediaKind.Audio -> mediaDecodeVerifier.verify(input, cleaned)
            MediaKind.Document -> pdfVerifier.verify(cleaned, inspection.pageCount)
            else -> decodeVerifier.verify(format, input, cleaned)
        }
        return when (decodeCheck) {
            DecodeCheck.Passed -> CleanedResult(report)
            DecodeCheck.Skipped -> CleanedResult(report, decodeCheckSkipped = true)
            DecodeCheck.Failed -> FailedResult(WipeFailure.DecodeFailed)
        }
    }

    private fun write(file: SelectedFile,
                      cleaned: File,
                      destination: WipeDestination,
                      created: PendingWrite?,
                      format: FileFormat,
                      monitor: WipeMonitor): Boolean {
        val total = cleaned.length()
        val progress = { output: OutputStream -> progressStream(output, total, WipePhase.Writing, monitor) }
        return try {
            when (destination) {
                OverwriteDestination -> replace(file, cleaned, format, monitor)
                is DocumentDestination -> {
                    // With the length known, a document that reached it before a kill is kept.
                    created?.let { pendingWrites.expect(it, total) }
                    documentStore.writeDocument(destination.uri, cleaned, progress)
                }
                is FolderDestination -> writeToFolder(destination, file.displayName, cleaned, format, progress)
                is LocalFileDestination -> moveTo(destination.file, cleaned)
            }
            true
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            Log.w(TAG, "Couldn't write a cleaned file: ${e.javaClass.simpleName}")
            false
        }
    }

    /* The verified copy is kept and journaled before the original is truncated, so a kill mid-copy
       is finished on the next launch. A failure once the original was opened keeps the copy too, for
       the user to save elsewhere; a failure before that leaves the original untouched. */
    private fun replace(file: SelectedFile,
                        cleaned: File,
                        format: FileFormat,
                        monitor: WipeMonitor) {
        val entry = pendingWrites.startReplacement(file.uri, file.displayName, OutputMimeType.of(file.displayName, format), cleaned)
        val keptCopy = File(checkNotNull(entry.keptCopy))
        var isOriginalOpened = false
        try {
            // Truncating the original has already happened by the first write, so nothing here may cancel it.
            documentStore.writeDocument(file.uri, keptCopy) { output ->
                isOriginalOpened = true
                progressStream(output, keptCopy.length(), WipePhase.Writing, monitor) { false }
            }
        } catch (e: Exception) {
            if (isOriginalOpened == false) {
                pendingWrites.finish(entry)
            }
            throw e
        }
        pendingWrites.finish(entry)
    }

    private fun writeToFolder(destination: FolderDestination,
                              sourceName: String,
                              cleaned: File,
                              format: FileFormat,
                              wrapOutput: (OutputStream) -> OutputStream) {
        val mimeType = OutputMimeType.of(destination.displayName, format)
        val created = documentStore.createInFolder(destination.treeUri, mimeType, destination.displayName)
        val entry = try {
            pendingWrites.startCreatedDocument(created, sourceName, cleaned.length(), grantUri = destination.treeUri)
        } catch (e: Exception) {
            documentStore.delete(created)
            throw e
        }
        try {
            documentStore.writeDocument(created, cleaned, wrapOutput)
        } catch (e: Exception) {
            documentStore.delete(created)
            pendingWrites.finish(entry)
            throw e
        }
        pendingWrites.finish(entry)
    }

    // Both live in the app's cache, so a rename avoids holding a second copy of a large video.
    private fun moveTo(destination: File,
                       cleaned: File) {
        if (cleaned.renameTo(destination) == false) {
            cleaned.copyTo(destination, overwrite = true)
        }
    }

    private fun inspectOrNull(handler: FormatHandler?,
                              input: SeekableByteChannel): InspectionResult? {
        if (handler == null) {
            return null
        }
        return try {
            handler.inspect(input)
        } catch (_: MalformedFileException) {
            null
        }
    }

    // Display only, so a file ExifInterface can't read just shows no tags.
    private fun readExifDetails(format: FileFormat,
                                input: SeekableByteChannel): Map<String, String> {
        if (ExifDetailReader.supports(format) == false) {
            return emptyMap()
        }
        return try {
            // Not closed: closing a channel-backed stream would close the channel.
            input.position(0)
            ExifDetailReader.read(Channels.newInputStream(input))
        } catch (e: CancellationException) {
            throw e
        } catch (_: Exception) {
            // ExifInterface lets some parse errors through, e.g. NumberFormatException for a two-value Compression tag.
            emptyMap()
        }
    }

    private fun <T> withSource(file: SelectedFile,
                               localCopy: File?,
                               monitor: WipeMonitor,
                               block: (SeekableByteChannel) -> T): T {
        val copy = openLocalCopy(localCopy) ?: return withSeekableSource(file.uri, file.byteSize, monitor, block)
        return copy.use(block)
    }

    // Null without a copy, or when the system has cleared it from the cache since inspection.
    private fun openLocalCopy(localCopy: File?): FileChannel? {
        if (localCopy == null) {
            return null
        }
        return try {
            FileChannel.open(localCopy.toPath())
        } catch (_: NoSuchFileException) {
            null
        }
    }

    private fun <T> withSeekableSource(uri: Uri,
                                       expectedSize: Long,
                                       monitor: WipeMonitor,
                                       block: (SeekableByteChannel) -> T): T {
        val [result, download] = readKeepingDownload(uri, expectedSize, monitor, block)
        download?.delete()
        return result
    }

    /*
     * Handlers need random access. Most providers hand back a regular file, but some (cloud
     * providers, mostly) return a pipe, which can't seek; those are copied to a temp file first.
     * For a cloud file that copy is the download, so it reports progress and can be canceled. It's
     * returned with the result for the caller to delete, and deleted here if anything throws.
     */
    private fun <T> readKeepingDownload(uri: Uri,
                                        expectedSize: Long,
                                        monitor: WipeMonitor,
                                        block: (SeekableByteChannel) -> T): Pair<T, File?> {
        documentStore.openFileDescriptor(uri).use { descriptor ->
            if (descriptor.statSize >= 0) {
                return FileInputStream(descriptor.fileDescriptor).use { block(it.channel) } to null
            }
        }
        val download = tempFileStore.create()
        var isReturned = false
        try {
            monitor.onProgress(WipePhase.Reading, null)
            documentStore.copyTo(uri, download) { progressStream(it, expectedSize, WipePhase.Reading, monitor) }
            val result = FileChannel.open(download.toPath()).use(block)
            isReturned = true
            return result to download
        } finally {
            if (isReturned == false) {
                download.delete()
            }
        }
    }

    // endregion Methods
}
