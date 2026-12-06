package com.prateekmahendrakar.metadatawiper.wipe

import com.prateekmahendrakar.metadatawiper.storage.PendingWrite
import com.prateekmahendrakar.metadatawiper.storage.PendingWriteKind

// What to do on launch with a file that a process kill left half-written. A null length is unknown.
object RecoveryPlan {

    // region Methods

    fun actionFor(entry: PendingWrite,
                  keptCopyLength: Long?,
                  targetLength: Long?): RecoveryAction {
        val isComplete = { length: Long? -> entry.expectedLength > 0 && length == entry.expectedLength }
        return when (entry.kind) {
            PendingWriteKind.Replacement -> if (isComplete(keptCopyLength)) RecoveryAction.Rewrite else RecoveryAction.ReportLost
            PendingWriteKind.CreatedDocument -> if (isComplete(targetLength)) RecoveryAction.KeepDocument else RecoveryAction.DeleteDocument
        }
    }

    // endregion Methods
}
