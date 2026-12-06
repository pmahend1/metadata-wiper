package com.prateekmahendrakar.metadatawiper.wipe

enum class RecoveryNoticeKind {
    // An interrupted replacement was finished from the kept copy.
    Finished,

    // An interrupted replacement had no kept copy left to finish it with.
    Lost,
    Saved,
    SaveFailed
}
