package com.prateekmahendrakar.metadatawiper.ui

import android.text.format.Formatter
import androidx.compose.runtime.Composable
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.pluralStringResource
import androidx.compose.ui.res.stringResource
import com.prateekmahendrakar.metadatawiper.R
import com.prateekmahendrakar.metadatawiper.metadata.FileFormat
import com.prateekmahendrakar.metadatawiper.metadata.UnsupportedReason
import com.prateekmahendrakar.metadatawiper.wipe.SelectedFile

// "JPEG · 3.2 MB" or "PDF · 1.1 MB · 12 pages": the detected format, which may differ from what the file name says.
@Composable
fun fileDetailsText(file: SelectedFile): String {
    val size = Formatter.formatShortFileSize(LocalContext.current, file.byteSize)
    val pageCount = file.pageCount
    if (pageCount == null) {
        return stringResource(id = R.string.file_details, formatName(file.format), size)
    }
    val pages = pluralStringResource(id = R.plurals.page_count, count = pageCount, pageCount)
    return stringResource(id = R.string.file_details_with_pages, formatName(file.format), size, pages)
}

@Composable
fun unsupportedText(format: FileFormat,
                    reason: UnsupportedReason): String {
    return when (reason) {
        UnsupportedReason.UnknownFormat -> stringResource(id = R.string.unknown_format)
        UnsupportedReason.NotYetSupported -> stringResource(id = R.string.unsupported_format, formatName(format))
        UnsupportedReason.InStreamMetadata -> stringResource(id = R.string.unsupported_in_stream)
        UnsupportedReason.Encrypted -> stringResource(id = R.string.unsupported_encrypted)
        UnsupportedReason.ExternalReferences -> stringResource(id = R.string.unsupported_external_references)
        UnsupportedReason.Signed -> stringResource(id = R.string.unsupported_signed)
    }
}

fun formatName(format: FileFormat): String {
    return when (format) {
        FileFormat.WebP -> "WebP"
        FileFormat.QuickTime -> "MOV"
        FileFormat.ThreeGpp -> "3GP"
        FileFormat.Matroska -> "MKV"
        FileFormat.WebM -> "WebM"
        FileFormat.MpegTs -> "MPEG-TS"
        FileFormat.MpegPs -> "MPEG-PS"
        FileFormat.Ogg -> "Ogg"
        FileFormat.Opus -> "Opus"
        FileFormat.AmrWb -> "AMR-WB"
        FileFormat.Unknown -> "?"
        else -> format.name.uppercase()
    }
}
