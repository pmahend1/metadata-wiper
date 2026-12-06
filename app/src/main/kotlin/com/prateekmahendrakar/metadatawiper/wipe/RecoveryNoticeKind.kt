package com.prateekmahendrakar.metadatawiper.wipe

enum class RecoveryNoticeKind {
    // An interrupted replace was finished from the kept copy.
    Finished,

    // An interrupted replace had no kept copy left to finish it with.
    Lost,
    Saved,
    SaveFailed
}
