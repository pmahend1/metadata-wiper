package com.prateekmahendrakar.metadatawiper.storage

/*
 * A file being written that a process kill could leave incomplete. keptCopy and mimeType are set
 * only for a Replacement. grantUri is the URI whose persistable permission was taken while
 * writing, so it can be released afterwards, and is null when none was taken. expectedLength is
 * -1 until known.
 */
data class PendingWrite(val id: String,
                        val kind: PendingWriteKind,
                        val targetUri: String,
                        val displayName: String,
                        val expectedLength: Long = -1L,
                        val keptCopy: String? = null,
                        val mimeType: String? = null,
                        val grantUri: String? = null)
