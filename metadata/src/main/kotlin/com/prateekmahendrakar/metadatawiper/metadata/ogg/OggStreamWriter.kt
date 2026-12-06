package com.prateekmahendrakar.metadatawiper.metadata.ogg

import com.prateekmahendrakar.metadatawiper.metadata.MalformedFileException
import com.prateekmahendrakar.metadatawiper.metadata.io.BinaryReader
import java.io.OutputStream

/*
 * The output side of an Ogg strip. Each link's identification page is copied, its new header
 * pages written, and its later pages copied with their sequence numbers moved, one page in
 * memory at a time. A link whose header page count didn't change is copied as it is.
 */
object OggStreamWriter {

    // region Methods

    fun write(reader: BinaryReader,
              output: OutputStream,
              plan: OggStripPlan) {
        val pages = OggPageReader(reader)
        var position = 0L
        for (link in plan.links) {
            reader.copyTo(output, position, link.headerSpan.start)
            output.write(link.headerPages)
            position = link.headerSpan.end
            if (link.sequenceShift == 0) {
                continue
            }
            while (position < link.end) {
                val page = pages.read(position) ?: throw MalformedFileException("Ogg page at offset $position changed while cleaning")
                output.write(OggPageWriter.renumbered(page, page.sequence + link.sequenceShift))
                position = page.span.end
            }
        }
        reader.copyTo(output, position, plan.audioEnd)
    }

    // endregion Methods
}
