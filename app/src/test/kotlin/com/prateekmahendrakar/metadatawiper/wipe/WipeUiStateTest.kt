package com.prateekmahendrakar.metadatawiper.wipe

import android.net.Uri
import com.prateekmahendrakar.metadatawiper.metadata.FileFormat
import com.prateekmahendrakar.metadatawiper.metadata.InspectionResult
import com.prateekmahendrakar.metadatawiper.metadata.MetadataCategory
import com.prateekmahendrakar.metadatawiper.metadata.MetadataItem
import com.prateekmahendrakar.metadatawiper.metadata.MetadataWarning
import com.prateekmahendrakar.metadatawiper.metadata.MetadataWarningKind
import com.prateekmahendrakar.metadatawiper.metadata.StripOptions
import com.prateekmahendrakar.metadatawiper.metadata.StripReport
import com.prateekmahendrakar.metadatawiper.metadata.UnsupportedReason
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner

@RunWith(RobolectricTestRunner::class)
class WipeUiStateTest {

    // region State

    private val cleaned = CleanedResult(StripReport(removed = listOf(MetadataItem(MetadataCategory.Location, "GPS")), kept = emptyList(), warnings = emptyList()))

    private val photo = file(0, "photo.jpg", FileFormat.Jpeg, items = listOf(MetadataItem(MetadataCategory.Location, "GPS")))
    private val video = file(1, "clip.mp4", FileFormat.Mp4, items = listOf(MetadataItem(MetadataCategory.DateTime, "Created")))
    private val recording = file(2, "memo.m4a", FileFormat.Mp4, items = listOf(MetadataItem(MetadataCategory.DateTime, "Created")))
    private val song = file(3, "song.mp3", FileFormat.Mp3, items = listOf(MetadataItem(MetadataCategory.People, "Artist")))
    private val colorOnly = file(4, "icc.png", FileFormat.Png, items = listOf(MetadataItem(MetadataCategory.ColorProfile, "ICC")))
    private val encrypted = file(5, "locked.pdf", FileFormat.Pdf, items = null, reason = UnsupportedReason.Encrypted)
    private val damaged = file(6, "broken.jpg", FileFormat.Jpeg, items = null)

    // endregion State

    // region Methods

    @Test
    fun theBackupTipFollowsAReplacedPhotoOrVideo() {
        assertTrue(replaced(photo).showsBackupTip)
        assertTrue(replaced(video).showsBackupTip)
        assertFalse(replaced(recording).showsBackupTip)
        assertFalse(replaced(song).showsBackupTip)
        assertFalse(WipeUiState(results = listOf(FileWipeResult(photo, cleaned)), lastAction = WipeAction.Saved).showsBackupTip)
        assertFalse(WipeUiState(results = listOf(FileWipeResult(photo, FailedResult(WipeFailure.WriteFailed))), lastAction = WipeAction.Replaced).showsBackupTip)
    }

    @Test
    fun filesThatCannotBeCleanedAreCountedByReason() {
        val state = WipeUiState(files = listOf(photo, encrypted, damaged))

        assertEquals(2, state.uncleanableCount)
        assertEquals(mapOf(SkipReason.Unsupported(UnsupportedReason.Encrypted) to 1, SkipReason.Damaged to 1), state.skipReasons)
    }

    @Test
    fun onlyFilesWithSomethingToRemoveAreWritten() {
        val state = WipeUiState(files = listOf(photo, colorOnly, encrypted))
        val options = StripOptions()

        assertTrue(state.hasRemovableMetadata(options))
        assertEquals(1, state.fileCount(WipeAction.Replaced, options))
        assertEquals(WipeSpace.neededToSave(listOf(photo.maxOutputSize)), state.spaceToSave(options))
        assertEquals(WipeSpace.neededToShare(listOf(photo.maxOutputSize, colorOnly.maxOutputSize)), state.spaceToShare)
        assertFalse(WipeUiState(files = listOf(colorOnly)).hasRemovableMetadata(options))
        assertTrue(WipeUiState(files = listOf(colorOnly)).hasRemovableMetadata(StripOptions(keepColorProfile = false)))
    }

    @Test
    fun resultsThatCanBeSharedAgainKeepTheirFilesInUse() {
        val state = WipeUiState(files = listOf(song),
                                results = listOf(FileWipeResult(photo, cleaned),
                                                 FileWipeResult(video, NothingToRemoveResult()),
                                                 FileWipeResult(damaged, FailedResult(WipeFailure.Malformed))))

        assertTrue(state.hasShareableResults)
        assertEquals(listOf(photo, video), state.shareableResults.map { it.file })
        assertEquals(setOf(song.id, photo.id, video.id), state.fileIdsInUse)
        assertEquals(WipeSummary.of(state.results.map { it.result }), state.summary)
        assertFalse(WipeUiState().hasShareableResults)
    }

    @Test
    fun aRemovedFileGoesByItsId() {
        val twice = photo.copy(id = 9)

        assertEquals(listOf(twice), WipeUiState(files = listOf(photo, twice)).withoutFile(photo.id).files)
    }

    @Test
    fun aFileKnowsWhatItIs() {
        assertTrue(recording.isAudio)
        assertFalse(recording.isPhotoOrVideo)
        assertTrue(song.isAudio)
        assertFalse(video.isAudio)
        assertEquals(setOf(MetadataCategory.Location), photo.removableCategories(StripOptions()))
        assertEquals(emptySet<MetadataCategory>(), encrypted.removableCategories(StripOptions()))
        assertNull(photo.pageCount)
        assertEquals(3, file(7, "doc.pdf", FileFormat.Pdf, items = emptyList(), pageCount = 3).pageCount)
    }

    @Test
    fun aFileShowsItsWarningsOnlyWhenCleaningWouldLeaveItUnchanged() {
        val warnings = listOf(MetadataWarning(MetadataWarningKind.ThumbnailKept))
        val unchanged = colorOnly.copy(inspection = colorOnly.inspection?.copy(warnings = warnings))

        assertEquals(warnings, unchanged.warningsWhenUnchanged(StripOptions()))
        assertEquals(emptyList<MetadataWarning>(), unchanged.warningsWhenUnchanged(StripOptions(keepColorProfile = false)))
        assertEquals(emptyList<MetadataWarning>(), colorOnly.warningsWhenUnchanged(StripOptions()))
        assertEquals(emptyList<MetadataWarning>(), damaged.warningsWhenUnchanged(StripOptions()))
    }

    private fun replaced(file: SelectedFile): WipeUiState = WipeUiState(results = listOf(FileWipeResult(file, cleaned)), lastAction = WipeAction.Replaced)

    private fun file(id: Long,
                     name: String,
                     format: FileFormat,
                     items: List<MetadataItem>?,
                     reason: UnsupportedReason? = null,
                     pageCount: Int? = null): SelectedFile {
        return SelectedFile(id = id,
                            uri = Uri.parse("content://provider/document/$id"),
                            displayName = name,
                            format = format,
                            byteSize = 1_000 * (id + 1),
                            inspection = items?.let { InspectionResult(format, it, pageCount = pageCount) },
                            metadataGroups = emptyList(),
                            unsupportedReason = reason)
    }

    // endregion Methods
}
