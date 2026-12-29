package com.prateekmahendrakar.metadatawiper.ui

import androidx.annotation.StringRes
import androidx.compose.runtime.Composable
import androidx.compose.ui.res.stringResource
import com.prateekmahendrakar.metadatawiper.R
import com.prateekmahendrakar.metadatawiper.metadata.MetadataWarning
import com.prateekmahendrakar.metadatawiper.metadata.MetadataWarningKind

object WarningText {

    // region Methods

    @Composable
    fun textFor(warning: MetadataWarning): String = stringResource(id = of(warning.kind), warning.types.joinToString())

    // Strings for the Unknown… kinds take the unrecognized types as their one argument, VideoStreamNotChecked its codecs, PictureDataNotChecked its item types, UnreferencedDataKept its size, and ImageMetadataNotChecked a count.
    @StringRes
    fun of(kind: MetadataWarningKind): Int {
        return when (kind) {
            MetadataWarningKind.DamagedExif -> R.string.warning_damaged_exif
            MetadataWarningKind.DamagedTag -> R.string.warning_damaged_tag
            MetadataWarningKind.ThumbnailKept -> R.string.warning_thumbnail_kept
            MetadataWarningKind.AuxiliaryImagesKept -> R.string.warning_auxiliary_kept
            MetadataWarningKind.SubtitleTracksKept -> R.string.warning_subtitles_kept
            MetadataWarningKind.ChaptersKept -> R.string.warning_chapters_kept
            MetadataWarningKind.FontAttachmentsKept -> R.string.warning_fonts_kept
            MetadataWarningKind.UnreferencedDataKept -> R.string.warning_unreferenced_kept
            MetadataWarningKind.UnknownBoxesKept -> R.string.warning_unknown_boxes
            MetadataWarningKind.UnknownItemTypesKept -> R.string.warning_unknown_items
            MetadataWarningKind.UnknownPropertiesKept -> R.string.warning_unknown_properties
            MetadataWarningKind.UnknownTracksKept -> R.string.warning_unknown_tracks
            MetadataWarningKind.UnknownElementsKept -> R.string.warning_unknown_elements
            MetadataWarningKind.VideoStreamNotChecked -> R.string.warning_video_stream_not_checked
            MetadataWarningKind.PictureDataNotChecked -> R.string.warning_picture_data_not_checked
            MetadataWarningKind.XfaFormKept -> R.string.warning_xfa_form_kept
            MetadataWarningKind.ImageMetadataNotChecked -> R.string.warning_image_metadata_not_checked
            MetadataWarningKind.AttachmentsKept -> R.string.warning_attachments_kept
        }
    }

    // endregion Methods
}
