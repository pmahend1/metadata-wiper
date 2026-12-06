package com.prateekmahendrakar.metadatawiper.wipe

enum class RecoveryAction {
    // Copy the kept file over the original again.
    Rewrite,

    // The kept copy is gone or incomplete, so the replacement can't be finished.
    ReportLost,

    // The document was filled before the process was killed.
    KeepDocument,
    DeleteDocument
}
