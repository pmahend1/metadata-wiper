package com.prateekmahendrakar.metadatawiper.metadata.mpeg

// One stream a program map lists.
data class ElementaryStream(val pid: Int,
                            val streamType: Int,
                            val label: StreamLabel)
