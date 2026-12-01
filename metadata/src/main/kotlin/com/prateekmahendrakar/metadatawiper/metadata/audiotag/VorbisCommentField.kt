package com.prateekmahendrakar.metadatawiper.metadata.audiotag

/*
 * One `NAME=value` entry of a Vorbis comment. [name] is upper-cased, since names are
 * case-insensitive; [entry] is the entry as stored, so a kept field is copied unchanged.
 */
class VorbisCommentField(val name: String,
                         val value: String,
                         val entry: ByteArray)
