package com.prateekmahendrakar.metadatawiper.wipe

import com.prateekmahendrakar.metadatawiper.storage.DocumentVersion
import java.io.File

// A cloud file's download, kept from inspection with what the provider reported about the file before it.
data class LocalCopy(val file: File,
                     val version: DocumentVersion)
