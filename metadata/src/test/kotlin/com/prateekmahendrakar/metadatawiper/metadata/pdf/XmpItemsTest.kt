package com.prateekmahendrakar.metadatawiper.metadata.pdf

import com.prateekmahendrakar.metadatawiper.metadata.MetadataLabel
import org.junit.Assert.assertEquals
import org.junit.Test

class XmpItemsTest {

    // region State

    private val exif = "http://ns.adobe.com/exif/1.0/"

    // endregion State

    // region Methods

    @Test
    fun listsWhicheverCoordinateThePacketHas() {
        assertEquals(listOf("2,3E"), gps(property("GPSLongitude", "2,3E")))
        assertEquals(listOf("4,5N, 6,7W"), gps(property("GPSLatitude", "4,5N"), property("GPSLongitude", "6,7W")))
        assertEquals(emptyList<String>(), gps(property("GPSLatitude")))
    }

    private fun property(name: String,
                         vararg values: String): XmpProperty {
        return XmpProperty(exif, name).apply { this.values += values }
    }

    private fun gps(vararg properties: XmpProperty): List<String> {
        return XmpItems.of(properties.toList()).filter { it.label == MetadataLabel.GPS }.map { it.detail }
    }

    // endregion Methods
}
