package com.prateekmahendrakar.metadatawiper.metadata.audiotag

import com.prateekmahendrakar.metadatawiper.metadata.io.FileSpan

/*
 * A tag appended after the audio. An appended ID3v2 tag carries its frames in [id3Tag] and
 * has no [fields]. A damaged tag is one whose fields couldn't all be read; its span is still
 * sound, so it can be cut.
 */
data class TrailingTag(val kind: TrailingTagKind,
                       val span: FileSpan,
                       val fields: List<TagField>,
                       val isDamaged: Boolean = false,
                       val id3Tag: Id3Tag? = null)
