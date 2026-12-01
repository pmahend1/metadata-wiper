package com.prateekmahendrakar.metadatawiper.metadata.wav

import com.prateekmahendrakar.metadatawiper.metadata.MetadataCategory
import com.prateekmahendrakar.metadatawiper.metadata.MetadataItem
import com.prateekmahendrakar.metadatawiper.metadata.MetadataLabel
import java.util.Locale

/*
 * Lists a Broadcast WAV `bext` chunk (EBU Tech 3285): fixed-width text fields, a UMID and the
 * coding history. The UMID's material number can be built from the recorder's MAC address or
 * serial number, so it's reported as Device. A chunk shorter than the layout is read as if
 * zero-filled.
 */
object BroadcastExtensionReader {

    // region State

    private const val DESCRIPTION_END = 256
    private const val ORIGINATOR_END = 288
    private const val ORIGINATOR_REFERENCE_END = 320
    private const val ORIGINATION_DATE_END = 330
    private const val ORIGINATION_TIME_END = 338
    private const val UMID_START = 348
    private const val BASIC_UMID_END = 380
    private const val UMID_END = 412
    private const val CODING_HISTORY_START = 602

    // Display only: the coding history can run to kilobytes.
    private const val MAX_TEXT_SIZE = 1024

    // endregion State

    // region Methods

    fun items(data: ByteArray,
              byteSize: Long): List<MetadataItem> {
        val fields = data.copyOf(maxOf(data.size, CODING_HISTORY_START))
        val items = mutableListOf<MetadataItem>()
        fun add(category: MetadataCategory,
                label: String,
                value: String) {
            if (value.isNotEmpty()) {
                items += MetadataItem(category, label, value)
            }
        }

        add(MetadataCategory.Other, MetadataLabel.IMAGE_DESCRIPTION_PROPERTY, text(fields, 0, DESCRIPTION_END))
        add(MetadataCategory.People, MetadataLabel.ORIGINATOR, text(fields, DESCRIPTION_END, ORIGINATOR_END))
        add(MetadataCategory.Other, MetadataLabel.ORIGINATOR_REFERENCE, text(fields, ORIGINATOR_END, ORIGINATOR_REFERENCE_END))
        val date = text(fields, ORIGINATOR_REFERENCE_END, ORIGINATION_DATE_END)
        val time = text(fields, ORIGINATION_DATE_END, ORIGINATION_TIME_END)
        add(MetadataCategory.DateTime, MetadataLabel.RECORDING_DATE, listOf(date, time).filter { it.isNotEmpty() }.joinToString(" "))
        add(MetadataCategory.Device, MetadataLabel.UMID, umid(fields))
        add(MetadataCategory.Software, MetadataLabel.ENCODER_SETTINGS, text(fields, CODING_HISTORY_START, minOf(fields.size, CODING_HISTORY_START + MAX_TEXT_SIZE)))

        // An empty bext is still cut, so it's still listed.
        if (items.isEmpty()) {
            return listOf(MetadataItem(MetadataCategory.Other, MetadataLabel.TAGS, "bext", byteSize))
        }
        return items
    }

    // Hex, with the extended half left out when it's zero, as it is in most files.
    private fun umid(fields: ByteArray): String {
        val isExtended = (BASIC_UMID_END until UMID_END).any { fields[it] != 0.toByte() }
        val umid = fields.copyOfRange(UMID_START, if (isExtended) UMID_END else BASIC_UMID_END)
        if (umid.all { it == 0.toByte() }) {
            return ""
        }
        return umid.joinToString("") { "%02X".format(Locale.ROOT, it) }
    }

    private fun text(fields: ByteArray,
                     start: Int,
                     end: Int): String {
        val zero = (start until end).firstOrNull { fields[it] == 0.toByte() } ?: end
        return String(fields, start, zero - start, Charsets.ISO_8859_1).trim()
    }

    // endregion Methods
}
