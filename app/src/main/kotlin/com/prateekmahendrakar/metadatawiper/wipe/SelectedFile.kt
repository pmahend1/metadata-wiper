package com.prateekmahendrakar.metadatawiper.wipe

import android.net.Uri
import com.prateekmahendrakar.metadatawiper.metadata.FileFormat
import com.prateekmahendrakar.metadatawiper.metadata.InspectionResult
import com.prateekmahendrakar.metadatawiper.metadata.MediaKind
import com.prateekmahendrakar.metadatawiper.metadata.MetadataCategory
import com.prateekmahendrakar.metadatawiper.metadata.MetadataWarning
import com.prateekmahendrakar.metadatawiper.metadata.StripOptions
import com.prateekmahendrakar.metadatawiper.metadata.UnsupportedReason

/* A picked file, inspected once at selection so composables never touch the file. The id is unique
   per selection, so the same URI picked twice stays two files. unsupportedReason is null for a damaged file. */
data class SelectedFile(val id: Long,
                        val uri: Uri,
                        val displayName: String,
                        val format: FileFormat,
                        val byteSize: Long,
                        val inspection: InspectionResult?,
                        val metadataGroups: List<MetadataGroup>,
                        val unsupportedReason: UnsupportedReason? = null) {

    // region State

    // No inspection means the format has no handler yet or the file couldn't be parsed.
    val canBeCleaned: Boolean
        get() = inspection != null

    // Recorders write audio-only files with an MP4 or 3GP brand, so their name is the only sign they hold no video.
    val isAudio: Boolean
        get() = format.kind == MediaKind.Audio || (format.kind == MediaKind.Video && displayName.substringAfterLast('.', "").lowercase() in audioExtensions)

    val isPhotoOrVideo: Boolean
        get() = format.kind == MediaKind.Image || (format.kind == MediaKind.Video && isAudio == false)

    val maxOutputSize: Long
        get() = WipeSpace.maxOutputSize(format.kind, byteSize)

    val pageCount: Int?
        get() = inspection?.pageCount

    private companion object {
        private val audioExtensions = setOf("m4a", "m4b", "3ga")
    }

    // endregion State

    // region Methods

    fun hasRemovableMetadata(options: StripOptions): Boolean = removableCategories(options).isNotEmpty()

    // Cleaning reports its own warnings, so these are only for a file it would leave unchanged.
    fun warningsWhenUnchanged(options: StripOptions): List<MetadataWarning> {
        return if (hasRemovableMetadata(options)) emptyList() else inspection?.warnings ?: emptyList()
    }

    fun removableCategories(options: StripOptions): Set<MetadataCategory> {
        return inspection?.items?.filter { options.keeps(it) == false }
                                ?.map { it.category }
                                ?.toSet()
               ?: emptySet()
    }

    // endregion Methods
}
