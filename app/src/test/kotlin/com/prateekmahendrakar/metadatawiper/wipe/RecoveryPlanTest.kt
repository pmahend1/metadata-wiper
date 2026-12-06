package com.prateekmahendrakar.metadatawiper.wipe

import com.prateekmahendrakar.metadatawiper.storage.PendingWrite
import com.prateekmahendrakar.metadatawiper.storage.PendingWriteKind
import org.junit.Assert.assertEquals
import org.junit.Test

class RecoveryPlanTest {

    // region State

    private val replacement = PendingWrite(id = "r",
                                       kind = PendingWriteKind.Replacement,
                                       targetUri = "content://x/1",
                                       displayName = "clip.mp4",
                                       expectedLength = 500,
                                       keptCopy = "/recovery/r.kept")
    private val created = PendingWrite(id = "c",
                                       kind = PendingWriteKind.CreatedDocument,
                                       targetUri = "content://x/2",
                                       displayName = "clip.mp4",
                                       expectedLength = 500)

    // endregion State

    // region Methods

    @Test
    fun aReplacementWithItsWholeCopyIsWrittenAgain() {
        assertEquals(RecoveryAction.Rewrite, RecoveryPlan.actionFor(replacement, keptCopyLength = 500, targetLength = null))
    }

    @Test
    fun aReplacementWhoseCopyIsGoneIsReportedLost() {
        assertEquals(RecoveryAction.ReportLost, RecoveryPlan.actionFor(replacement, keptCopyLength = null, targetLength = null))
    }

    @Test
    fun aReplacementWhoseCopyIsCutShortIsReportedLost() {
        assertEquals(RecoveryAction.ReportLost, RecoveryPlan.actionFor(replacement, keptCopyLength = 200, targetLength = null))
    }

    @Test
    fun aDocumentThatReachedItsLengthIsKept() {
        assertEquals(RecoveryAction.KeepDocument, RecoveryPlan.actionFor(created, keptCopyLength = null, targetLength = 500))
    }

    @Test
    fun aDocumentCutShortIsDeleted() {
        assertEquals(RecoveryAction.DeleteDocument, RecoveryPlan.actionFor(created, keptCopyLength = null, targetLength = 200))
    }

    @Test
    fun aDocumentWhoseSizeIsUnknownIsDeleted() {
        assertEquals(RecoveryAction.DeleteDocument, RecoveryPlan.actionFor(created, keptCopyLength = null, targetLength = null))
    }

    // A kill during cleaning leaves an empty document, which must never count as complete.
    @Test
    fun aDocumentStartedBeforeItsLengthWasKnownIsDeleted() {
        val unknown = created.copy(expectedLength = -1)

        assertEquals(RecoveryAction.DeleteDocument, RecoveryPlan.actionFor(unknown, keptCopyLength = null, targetLength = 0))
        assertEquals(RecoveryAction.DeleteDocument, RecoveryPlan.actionFor(created.copy(expectedLength = 0), keptCopyLength = null, targetLength = 0))
    }

    // endregion Methods
}
