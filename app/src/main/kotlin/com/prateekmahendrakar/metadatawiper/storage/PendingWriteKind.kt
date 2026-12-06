package com.prateekmahendrakar.metadatawiper.storage

enum class PendingWriteKind {
    // A verified cleaned copy going over the original. An unfinished one is finished on launch.
    Replacement,

    // A document the app created for its output (Save as, Save to folder). An unfinished one is deleted.
    CreatedDocument
}
