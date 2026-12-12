package com.prateekmahendrakar.metadatawiper.metadata.pdf

import org.junit.Assert.assertEquals
import org.junit.Test

class XmpSummaryReaderTest {

    // region Methods

    @Test
    fun readsAttributeElementAndArrayProperties() {
        val packet = """
            <?xpacket begin="" id="W5M0MpCehiHzreSzNTczkc9d"?>
            <x:xmpmeta xmlns:x="adobe:ns:meta/">
              <rdf:RDF xmlns:rdf="http://www.w3.org/1999/02/22-rdf-syntax-ns#">
                <rdf:Description rdf:about="" xmlns:xmp="http://ns.adobe.com/xap/1.0/" xmp:CreatorTool="Writer &amp; Co">
                  <xmp:CreateDate>2026-09-12T10:00:00Z</xmp:CreateDate>
                </rdf:Description>
                <rdf:Description rdf:about="" xmlns:d="http://purl.org/dc/elements/1.1/"
                                 xmlns:mm="http://ns.adobe.com/xap/1.0/mm/" xmlns:evt="http://ns.adobe.com/xap/1.0/sType/ResourceEvent#">
                  <d:creator><rdf:Seq><rdf:li>Bob</rdf:li><rdf:li>Carol</rdf:li></rdf:Seq></d:creator>
                  <mm:History><rdf:Seq>
                    <rdf:li rdf:parseType="Resource"><evt:action>saved</evt:action></rdf:li>
                    <rdf:li evt:action="saved" evt:when="2026-09-13"/>
                  </rdf:Seq></mm:History>
                </rdf:Description>
              </rdf:RDF>
            </x:xmpmeta>
            <?xpacket end="w"?>
        """.trimIndent()
        val properties = XmpSummaryReader.read(packet.toByteArray()).associateBy { it.name }
        assertEquals(listOf("Writer & Co"), properties.getValue("CreatorTool").values)
        assertEquals(listOf("2026-09-12T10:00:00Z"), properties.getValue("CreateDate").values)
        assertEquals("http://purl.org/dc/elements/1.1/", properties.getValue("creator").namespace)
        assertEquals(listOf("Bob", "Carol"), properties.getValue("creator").values)
        assertEquals(2, properties.getValue("History").itemCount)
    }

    // The DTD is skipped, so its entity is never defined and the reference stays as text.
    @Test
    fun neverExpandsDocumentTypeEntities() {
        val packet = """
            <!DOCTYPE x [<!ENTITY secret SYSTEM "file:///etc/passwd">]>
            <rdf:RDF xmlns:rdf="http://www.w3.org/1999/02/22-rdf-syntax-ns#">
              <rdf:Description xmlns:dc="http://purl.org/dc/elements/1.1/"><dc:title>&secret;</dc:title></rdf:Description>
            </rdf:RDF>
        """.trimIndent()
        assertEquals(listOf("&secret;"), XmpSummaryReader.read(packet.toByteArray()).single().values)
    }

    @Test
    fun keepsWhatItFoundBeforeDamage() {
        val packet = """<rdf:RDF xmlns:rdf="http://www.w3.org/1999/02/22-rdf-syntax-ns#"><rdf:Description xmlns:a="urn:a" a:one="1"><a:two>2</a:two><a:three attr='cut"""
        val properties = XmpSummaryReader.read(packet.toByteArray())
        assertEquals(listOf("one", "two"), properties.map { it.name })
        assertEquals(listOf("2"), properties[1].values)
    }

    @Test
    fun ignoresPropertiesOutsideRdf() {
        assertEquals(emptyList<XmpProperty>(), XmpSummaryReader.read("<a><b>text</b></a>".toByteArray()))
    }

    // A reference to a code point Unicode doesn't have stays as text.
    @Test
    fun readsCharacterReferencesAndCharacterData() {
        val packet = """<rdf:RDF xmlns:rdf="${XmpSummaryReader.RDF_NAMESPACE}"><rdf:Description xmlns:a="urn:a">""" +
                     """<a:one>&#65;&#x42;&#x110000;</a:one><a:two><![CDATA[<raw>]]></a:two></rdf:Description></rdf:RDF>"""
        val properties = XmpSummaryReader.read(packet.toByteArray())
        assertEquals(listOf(listOf("AB&#x110000;"), listOf("<raw>")), properties.map { it.values })
    }

    @Test
    fun readsUtf16PacketsByTheirByteOrderMark() {
        val packet = """<rdf:RDF xmlns:rdf="${XmpSummaryReader.RDF_NAMESPACE}"><rdf:Description xmlns:a="urn:a" a:one="é"/></rdf:RDF>"""
        val bigEndian = byteArrayOf(0xFE.toByte(), 0xFF.toByte()) + packet.toByteArray(Charsets.UTF_16BE)
        val littleEndian = byteArrayOf(0xFF.toByte(), 0xFE.toByte()) + packet.toByteArray(Charsets.UTF_16LE)
        for (bytes in listOf(bigEndian, littleEndian)) {
            assertEquals(listOf("é"), XmpSummaryReader.read(bytes).single().values)
        }
    }

    @Test
    fun readsDefaultNamespacesAndUnprefixedNames() {
        val packet = """<!-- comment --></stray><![CDATA[outside]]><x:xmpmeta xmlns:x="adobe:ns:meta/" x:xmptk="tool">""" +
                     """<RDF xmlns="${XmpSummaryReader.RDF_NAMESPACE}"><Description xmlns:a="urn:a" xml:lang="en" plain="p" a:spaced = 'q'>""" +
                     """<z:unknown>u</z:unknown><a:empty/><a:tagged a:attr="t"/></Description></RDF></x:xmpmeta>tail"""
        val properties = XmpSummaryReader.read(packet.toByteArray())
        assertEquals(listOf("" to "plain", "urn:a" to "spaced", "" to "unknown", "urn:a" to "empty", "urn:a" to "tagged"),
                     properties.map { it.namespace to it.name })
        assertEquals(listOf(listOf("p"), listOf("q"), listOf("u"), emptyList(), listOf("t")), properties.map { it.values })
    }

    // Only an rdf:li of a container directly inside a property counts as one of its items.
    @Test
    fun countsOnlyTheItemsOfAPropertysOwnContainer() {
        val packet = """<rdf:li xmlns:rdf="${XmpSummaryReader.RDF_NAMESPACE}">0</rdf:li>""" +
                     """<rdf:RDF xmlns:rdf="${XmpSummaryReader.RDF_NAMESPACE}"><rdf:Description xmlns:a="urn:a">""" +
                     """<a:direct><rdf:li>1</rdf:li></a:direct>""" +
                     """<a:other><rdf:Description><rdf:li>2</rdf:li></rdf:Description></a:other>""" +
                     """<a:nested><rdf:Bag><rdf:Seq><rdf:li>3</rdf:li></rdf:Seq></rdf:Bag></a:nested>""" +
                     """<rdf:Seq><rdf:li>4</rdf:li></rdf:Seq>""" +
                     """<a:counted><rdf:Alt><rdf:li>5</rdf:li></rdf:Alt></a:counted></rdf:Description></rdf:RDF>"""
        val counts = XmpSummaryReader.read(packet.toByteArray()).associate { it.name to it.itemCount }
        assertEquals(mapOf("direct" to 0, "other" to 0, "nested" to 0, "Seq" to 0, "counted" to 1), counts)
    }

    @Test
    fun keepsReferencesItCantDecode() {
        val packet = """<rdf:RDF xmlns:rdf="${XmpSummaryReader.RDF_NAMESPACE}"><rdf:Description xmlns:a="urn:a">""" +
                     """<a:one>&#99999999999;&#xFFFFFFFFFF;&nope;&lt;</a:one></rdf:Description></rdf:RDF>"""
        assertEquals(listOf("&#99999999999;&#xFFFFFFFFFF;&nope;<"), XmpSummaryReader.read(packet.toByteArray()).single().values)
    }

    @Test
    fun readsNothingFromPacketsTooShortForAByteOrderMark() {
        for (packet in listOf(byteArrayOf(0x3C), byteArrayOf(0xFE.toByte(), 0x3C), byteArrayOf(0xFF.toByte(), 0x3C))) {
            assertEquals(emptyList<XmpProperty>(), XmpSummaryReader.read(packet))
        }
    }

    @Test
    fun stopsAtEachKindOfDamagedTag() {
        val start = """<rdf:RDF xmlns:rdf="${XmpSummaryReader.RDF_NAMESPACE}"><rdf:Description xmlns:a="urn:a"><a:one>1</a:one>"""
        for (damage in listOf("<>", "<a:two", "<a:two ", "<a:two b=", "<a:two flag>", "<a:two b=c>", "<a:two b=\"c\"", "<![CDATA[cut", "<!-- cut")) {
            assertEquals(damage, listOf("one"), XmpSummaryReader.read((start + damage).toByteArray()).map { it.name })
        }
    }

    // endregion Methods
}
