package com.prateekmahendrakar.metadatawiper.metadata.audiotag

/*
 * One field of a trailing tag. Formats with a fixed set of fields (ID3v1, Enhanced TAG,
 * Lyrics3) use the matching ID3v2 frame ID as [key] (`TPE1` for the artist), so one label
 * table covers them all. APE items and unknown Lyrics3 fields keep the name the file gives
 * them. [value] is null for binary items, such as APE cover art.
 */
data class TagField(val key: String,
                    val value: String?)
