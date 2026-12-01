package com.prateekmahendrakar.metadatawiper.metadata.audiotag

/*
 * The tags FLAC, Ogg Vorbis and Opus share: a vendor string naming the encoder library, then
 * `NAME=value` fields. A damaged comment is one whose fields couldn't all be read; [fields]
 * holds those read before the damage.
 */
class VorbisComment(val vendor: String,
                    val fields: List<VorbisCommentField>,
                    val isDamaged: Boolean)
