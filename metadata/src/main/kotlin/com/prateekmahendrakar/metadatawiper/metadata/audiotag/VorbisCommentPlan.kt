package com.prateekmahendrakar.metadatawiper.metadata.audiotag

import com.prateekmahendrakar.metadatawiper.metadata.MetadataItem
import com.prateekmahendrakar.metadatawiper.metadata.MetadataWarning

// What a Vorbis comment holds, and the comment body to write in its place; null [rewritten] means the comment is cut.
class VorbisCommentPlan(val items: List<MetadataItem>,
                        val warnings: List<MetadataWarning>,
                        val rewritten: ByteArray?)
