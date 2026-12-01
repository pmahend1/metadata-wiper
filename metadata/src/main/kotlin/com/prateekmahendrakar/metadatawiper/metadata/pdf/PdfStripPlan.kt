package com.prateekmahendrakar.metadatawiper.metadata.pdf

import com.prateekmahendrakar.metadatawiper.metadata.MetadataItem
import com.prateekmahendrakar.metadatawiper.metadata.MetadataWarning

/*
 * What PdfWriter writes. [sources] maps each new object number (1…[objectCount]) to the input
 * object it's made from, or to MINIMAL_XMP_SOURCE or JPEG_LENGTH_SOURCE for the objects the
 * writer makes. [newNumbers] maps the other way; 0 means the reference is written as null.
 * [jpegLengths] gives each JPEG image's new number the number of its indirect /Length. Arrays
 * rather than maps, because a tagged document can have hundreds of thousands of objects.
 */
class PdfStripPlan(val version: String,
                   val cleaner: PdfObjectCleaner,
                   val sources: IntArray,
                   val objectCount: Int,
                   val newNumbers: IntArray,
                   val minimalXmp: ByteArray?,
                   val minimalXmpNumber: Int,
                   val jpegLengths: Map<Int, Int>,
                   val usesObjectStreams: Boolean,
                   val items: List<MetadataItem>,
                   val warnings: List<MetadataWarning>,
                   val uncheckedImageCount: Int) {

    // region State

    companion object {
        const val MINIMAL_XMP_SOURCE = -1
        const val JPEG_LENGTH_SOURCE = -2
    }

    // endregion State

    // region Methods

    fun newNumberOf(reference: PdfReference): Int {
        if (reference == PdfObjectCleaner.MINIMAL_XMP) {
            return minimalXmpNumber
        }
        return newNumbers.getOrElse(reference.number) { 0 }
    }

    // endregion Methods
}
