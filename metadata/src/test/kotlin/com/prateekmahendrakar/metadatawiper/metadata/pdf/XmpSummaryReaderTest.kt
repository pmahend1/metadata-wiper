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
    fun stopsAtEachKindOfDamagedTag() {
        val start = """<rdf:RDF xmlns:rdf="${XmpSummaryReader.RDF_NAMESPACE}"><rdf:Description xmlns:a="urn:a"><a:one>1</a:one>"""
        for (damage in listOf("<>", "<a:two ", "<a:two flag>", "<a:two b=c>", "<a:two b=\"c\"", "<![CDATA[cut")) {
            assertEquals(damage, listOf("one"), XmpSummaryReader.read((start + damage).toByteArray()).map { it.name })
        }
    }

    // endregion Methods
}
