package com.prateekmahendrakar.metadatawiper.metadata.pdf

import com.prateekmahendrakar.metadatawiper.metadata.io.DiscardingOutputStream
import com.prateekmahendrakar.metadatawiper.metadata.io.FileSpan
import java.security.DigestOutputStream
import java.security.MessageDigest

/*
 * The trailer's /ID as PdfWriter sets it: both halves the MD5 of everything before the
 * cross-reference section. It comes from the cleaned content alone, so it carries nothing from
 * the original's ID, time or path, and cleaning twice gives the same bytes. The reader
 * recognises it, so a cleaned file doesn't list its own ID as metadata.
 */
object PdfDocumentId {

    // region State

    private const val SIZE = 16

    // endregion State

    // region Methods

    fun newDigest(): MessageDigest = MessageDigest.getInstance("MD5")

    fun isDerivedFromContent(document: PdfDocument,
                             id: PdfArray): Boolean {
        val first = document.resolve(id.items.getOrNull(0)) as? PdfString ?: return false
        val second = document.resolve(id.items.getOrNull(1)) as? PdfString ?: return false
        val bodyEnd = document.startXref
        if (first.bytes.size != SIZE || first.bytes.contentEquals(second.bytes) == false) {
            return false
        }
        if (bodyEnd == null || document.headerOffset != 0L || bodyEnd > document.input.size) {
            return false
        }
        val digest = newDigest()
        document.input.copyTo(DigestOutputStream(DiscardingOutputStream, digest), FileSpan(0, bodyEnd))
        return digest.digest().contentEquals(first.bytes)
    }

    // endregion Methods
}
