package com.prateekmahendrakar.metadatawiper.metadata.pdf

import com.prateekmahendrakar.metadatawiper.metadata.MetadataCategory
import com.prateekmahendrakar.metadatawiper.metadata.MetadataItem
import com.prateekmahendrakar.metadatawiper.metadata.MetadataLabel

// The XMP properties worth naming in the report. Anything else is counted in the XMP item itself.
object XmpItems {

    // region State

    private const val DUBLIN_CORE = "http://purl.org/dc/elements/1.1/"
    private const val XMP_BASIC = "http://ns.adobe.com/xap/1.0/"
    private const val XMP_MEDIA_MANAGEMENT = "http://ns.adobe.com/xap/1.0/mm/"
    private const val ADOBE_PDF = "http://ns.adobe.com/pdf/1.3/"
    private const val EXIF = "http://ns.adobe.com/exif/1.0/"

    private const val MAX_DETAIL_LENGTH = 200

    private val labels = mapOf((DUBLIN_CORE to "creator") to (MetadataCategory.People to MetadataLabel.AUTHOR),
                               (DUBLIN_CORE to "title") to (MetadataCategory.Other to MetadataLabel.TITLE),
                               (DUBLIN_CORE to "description") to (MetadataCategory.Other to MetadataLabel.SUBJECT),
                               (DUBLIN_CORE to "subject") to (MetadataCategory.Other to MetadataLabel.KEYWORDS),
                               (ADOBE_PDF to "Keywords") to (MetadataCategory.Other to MetadataLabel.KEYWORDS),
                               (ADOBE_PDF to "Producer") to (MetadataCategory.Software to MetadataLabel.PRODUCER),
                               (XMP_BASIC to "CreatorTool") to (MetadataCategory.Software to MetadataLabel.CREATOR_TOOL),
                               (XMP_BASIC to "CreateDate") to (MetadataCategory.DateTime to MetadataLabel.CREATION_TIME),
                               (XMP_BASIC to "ModifyDate") to (MetadataCategory.DateTime to MetadataLabel.MODIFICATION_TIME),
                               (XMP_BASIC to "MetadataDate") to (MetadataCategory.DateTime to MetadataLabel.MODIFICATION_TIME),
                               (XMP_MEDIA_MANAGEMENT to "DocumentID") to (MetadataCategory.Other to MetadataLabel.DOCUMENT_ID),
                               (XMP_MEDIA_MANAGEMENT to "InstanceID") to (MetadataCategory.Other to MetadataLabel.DOCUMENT_ID),
                               (XMP_MEDIA_MANAGEMENT to "OriginalDocumentID") to (MetadataCategory.Other to MetadataLabel.DOCUMENT_ID))

    private val history = XMP_MEDIA_MANAGEMENT to "History"
    private val latitude = EXIF to "GPSLatitude"
    private val longitude = EXIF to "GPSLongitude"

    // endregion State

    // region Methods

    fun of(properties: List<XmpProperty>): List<MetadataItem> {
        val items = mutableListOf<MetadataItem>()
        val byKey = properties.associateBy { it.namespace to it.name }
        for (property in properties) {
            val (category, label) = labels[property.namespace to property.name] ?: continue
            for (value in property.values.distinct()) {
                items += MetadataItem(category, label, value.take(MAX_DETAIL_LENGTH))
            }
        }
        val edits = byKey[history]?.itemCount ?: 0
        if (edits > 0) {
            items += MetadataItem(MetadataCategory.Other, MetadataLabel.EDIT_HISTORY, edits.toString())
        }
        val gpsLatitude = byKey[latitude]?.values?.firstOrNull()
        val gpsLongitude = byKey[longitude]?.values?.firstOrNull()
        if (gpsLatitude != null || gpsLongitude != null) {
            items += MetadataItem(MetadataCategory.Location, MetadataLabel.GPS, listOfNotNull(gpsLatitude, gpsLongitude).joinToString(", "))
        }
        return items
    }

    // endregion Methods
}
