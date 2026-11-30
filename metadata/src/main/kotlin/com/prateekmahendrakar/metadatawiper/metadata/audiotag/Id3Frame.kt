package com.prateekmahendrakar.metadatawiper.metadata.audiotag

/*
 * One frame of an ID3v2 tag, as far as the report needs it. v2.2's three-letter IDs are given
 * as their v2.3 equivalents (`TP1` → `TPE1`). [description] is the part a frame names itself
 * by (a `TXXX` or `COMM` description, a `PRIV` owner, a `CHAP` element ID) and [value] its
 * text, URL, file name or email. Both are null for binary frames and for frames that are
 * compressed or encrypted. Picture contents are never loaded. [isPlain] says the payload is
 * stored as it is, with no format flags, so the frame can be copied into a rewritten tag.
 */
data class Id3Frame(val id: String,
                    val size: Long,
                    val description: String? = null,
                    val value: String? = null,
                    val pictureType: Int? = null,
                    val isPlain: Boolean = true)
