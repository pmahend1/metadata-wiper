package com.prateekmahendrakar.metadatawiper.metadata.audiotag

/*
 * The tags FLAC, Ogg Vorbis and Opus share: a vendor string naming the encoder library, then
 * `NAME=value` fields. A damaged comment is one whose fields couldn't all be read; [fields]
 * holds those read before the damage. [length] is the bytes read, so a container can tell
 * what it stores after the comment.
 */
class VorbisComment(val vendor: String,
                    val fields: List<VorbisCommentField>,
                    val isDamaged: Boolean,
                    val length: Int)
