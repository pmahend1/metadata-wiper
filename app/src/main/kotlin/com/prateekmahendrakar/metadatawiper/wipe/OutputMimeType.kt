package com.prateekmahendrakar.metadatawiper.wipe

import android.webkit.MimeTypeMap
import com.prateekmahendrakar.metadatawiper.metadata.FileFormat

/*
 * SAF providers treat the name's extension as part of the base name when it doesn't match the
 * MIME type in the device's own table: an MP4 saved as "clip.m4v" becomes "clip.m4v.mp4", and a
 * name clash on "clip.wav" sent as audio/wav (the table says audio/x-wav) gives "clip.wav (1)".
 */
object OutputMimeType {

    // region Methods

    fun of(displayName: String,
           format: FileFormat): String {
        val extension = displayName.substringAfterLast('.', "").lowercase()
        return MimeTypeMap.getSingleton().getMimeTypeFromExtension(extension) ?: format.mimeType
    }

    // endregion Methods
}
