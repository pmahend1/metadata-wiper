package com.prateekmahendrakar.metadatawiper.metadata.pdf

/*
 * A document's PDF/A claim from its XMP: the part of ISO 19005, the conformance level, and the
 * revision year PDF/A-4 adds. Removing the XMP would void the claim, so a cleaned PDF/A gets an
 * XMP packet holding only these. Values are checked against their short forms, so nothing
 * else from the original packet can ride along.
 */
data class PdfaIdentification(val part: String,
                              val conformance: String?,
                              val revision: String?) {

    // region State

    companion object {
        const val NAMESPACE = "http://www.aiim.org/pdfa/ns/id/"

        private val partPattern = Regex("[1-9]")
        private val conformancePattern = Regex("[A-Za-z]")
        private val revisionPattern = Regex("[0-9]{4}")

        fun of(properties: List<XmpProperty>): PdfaIdentification? {
            val part = valueOf(properties, "part", partPattern) ?: return null
            return PdfaIdentification(part,
                                      valueOf(properties, "conformance", conformancePattern),
                                      valueOf(properties, "rev", revisionPattern))
        }

        private fun valueOf(properties: List<XmpProperty>,
                            name: String,
                            pattern: Regex): String? {
            val value = properties.firstOrNull { it.namespace == NAMESPACE && it.name == name }?.values?.firstOrNull()?.trim()
            return value?.takeIf { pattern.matches(it) }
        }
    }

    // endregion State

    // region Methods

    fun toXmp(): ByteArray {
        val fields = StringBuilder("<pdfaid:part>$part</pdfaid:part>\n")
        conformance?.let { fields.append("<pdfaid:conformance>$it</pdfaid:conformance>\n") }
        revision?.let { fields.append("<pdfaid:rev>$it</pdfaid:rev>\n") }
        val packet = "<?xpacket begin=\"\uFEFF\" id=\"W5M0MpCehiHzreSzNTczkc9d\"?>\n" +
                     "<x:xmpmeta xmlns:x=\"adobe:ns:meta/\">\n" +
                     "<rdf:RDF xmlns:rdf=\"${XmpSummaryReader.RDF_NAMESPACE}\">\n" +
                     "<rdf:Description rdf:about=\"\" xmlns:pdfaid=\"$NAMESPACE\">\n" +
                     fields +
                     "</rdf:Description>\n" +
                     "</rdf:RDF>\n" +
                     "</x:xmpmeta>\n" +
                     "<?xpacket end=\"r\"?>"
        return packet.toByteArray(Charsets.UTF_8)
    }

    // endregion Methods
}
