package com.prateekmahendrakar.metadatawiper.metadata.matroska

import com.prateekmahendrakar.metadatawiper.metadata.MalformedFileException
import com.prateekmahendrakar.metadatawiper.metadata.ebml.EbmlElement
import com.prateekmahendrakar.metadatawiper.metadata.ebml.EbmlId
import com.prateekmahendrakar.metadatawiper.metadata.ebml.EbmlReader
import com.prateekmahendrakar.metadatawiper.metadata.ebml.EbmlWriter
import com.prateekmahendrakar.metadatawiper.metadata.io.BlankedRange

/*
 * The Segment's Tags rebuilt to hold only its song and movie info, for "keep song and movie
 * info". SeekHead and Cues hold Segment offsets, so the element stays exactly as long as it was:
 * the kept Tags (see MatroskaTagReader.keptTag), then a Void of zeros for the rest.
 */
class MediaInfoTags(private val ebml: EbmlReader,
                    private val tagReader: MatroskaTagReader) {

    // region Methods

    // The bytes to write over [tags]; null when nothing in it is kept, or it can't be parsed.
    fun rebuild(tags: EbmlElement): BlankedRange? {
        return try {
            val kept = ebml.children(tags).filter { it.id == EbmlId.TAG }.mapNotNull { tagReader.keptTag(it) }
            if (kept.isEmpty()) {
                return null
            }
            EbmlWriter.rewrite(tags, kept.fold(ByteArray(0)) { all, tag -> all + tag })
        } catch (_: MalformedFileException) {
            null
        }
    }

    // endregion Methods
}
