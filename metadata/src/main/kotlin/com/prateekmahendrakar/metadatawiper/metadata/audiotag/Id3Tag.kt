package com.prateekmahendrakar.metadatawiper.metadata.audiotag

import com.prateekmahendrakar.metadatawiper.metadata.io.FileSpan

/*
 * An ID3v2 tag: [span] covers the header, frames, padding and any footer. A damaged tag is
 * one whose frames couldn't all be walked; [frames] holds those read before the walk failed.
 * The span is sound either way, so the whole tag can still be cut.
 */
data class Id3Tag(val span: FileSpan,
                  val majorVersion: Int,
                  val frames: List<Id3Frame>,
                  val isDamaged: Boolean)
