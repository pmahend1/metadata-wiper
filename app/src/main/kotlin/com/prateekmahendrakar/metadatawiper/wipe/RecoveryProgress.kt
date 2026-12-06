package com.prateekmahendrakar.metadatawiper.wipe

// isReplacing is false while a kept copy is being saved somewhere else instead.
data class RecoveryProgress(val displayName: String,
                            val fraction: Float?,
                            val isReplacing: Boolean)
