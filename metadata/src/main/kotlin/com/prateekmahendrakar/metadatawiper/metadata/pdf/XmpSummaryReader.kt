package com.prateekmahendrakar.metadatawiper.metadata.pdf

/*
 * Lists the top-level properties of an XMP packet (the children and attributes of each
 * rdf:Description under rdf:RDF) with the text inside them. It's a forgiving tag scanner
 * rather than an XML parser: DTDs are skipped, never processed, so there are no external or
 * expanding entities, and a packet that stops making sense ends the scan with what was found.
 */
object XmpSummaryReader {

    // region State

    const val RDF_NAMESPACE = "http://www.w3.org/1999/02/22-rdf-syntax-ns#"
    private const val XML_NAMESPACE = "http://www.w3.org/XML/1998/namespace"
    private const val XMLNS = "xmlns"

    private val containers = setOf("Seq", "Bag", "Alt")
    private val entities = mapOf("amp" to "&", "lt" to "<", "gt" to ">", "quot" to "\"", "apos" to "'")
    private val entityPattern = Regex("&(#x[0-9a-fA-F]+|#[0-9]+|[a-zA-Z]+);")

    // endregion State

    // region Methods

    fun read(packet: ByteArray): List<XmpProperty> {
        val text = decode(packet)
        val properties = LinkedHashMap<Pair<String, String>, XmpProperty>()
        var current: XmpElement? = null
        var position = 0

        while (position < text.length) {
            val tagStart = text.indexOf('<', position)
            if (tagStart < 0) {
                break
            }
            current?.text?.append(decodeEntities(text.substring(position, tagStart)))
            position = when {
                text.startsWith("<!--", tagStart) -> endOf(text, "-->", tagStart)
                text.startsWith("<![CDATA[", tagStart) -> {
                    val end = text.indexOf("]]>", tagStart)
                    if (end < 0) {
                        break
                    }
                    current?.text?.append(text, tagStart + 9, end)
                    end + 3
                }
                text.startsWith("<?", tagStart) -> endOf(text, "?>", tagStart)
                text.startsWith("<!", tagStart) -> endOf(text, ">", tagStart)
                text.startsWith("</", tagStart) -> {
                    current?.let { finish(it) }
                    current = current?.parent
                    endOf(text, ">", tagStart)
                }
                else -> {
                    val tag = readTag(text, tagStart) ?: break
                    val element = open(tag, current, properties)
                    if (tag.selfClosing) {
                        finish(element)
                    } else {
                        current = element
                    }
                    tag.end
                }
            }
            if (position < 0) {
                break
            }
        }
        return properties.values.toList()
    }

    private fun open(tag: XmpTag,
                     parent: XmpElement?,
                     properties: MutableMap<Pair<String, String>, XmpProperty>): XmpElement {
        val prefixes = HashMap(parent?.prefixes ?: emptyMap())
        for ([name, value] in tag.attributes) {
            when {
                name == XMLNS -> prefixes[""] = value
                name.startsWith("$XMLNS:") -> prefixes[name.removePrefix("$XMLNS:")] = value
            }
        }
        val [namespace, localName] = resolve(tag.name, prefixes)
        val isRdf = namespace == RDF_NAMESPACE
        val parentRole = parent?.role ?: XmpElementRole.Outside

        val role = when {
            isRdf && localName == "RDF" -> XmpElementRole.Rdf
            parentRole == XmpElementRole.Rdf && isRdf && localName == "Description" -> XmpElementRole.Description
            parentRole == XmpElementRole.Description -> XmpElementRole.Property
            parentRole == XmpElementRole.Property || parentRole == XmpElementRole.InsideProperty -> XmpElementRole.InsideProperty
            else -> XmpElementRole.Outside
        }
        val property = when (role) {
            XmpElementRole.Property -> properties.getOrPut(namespace to localName) { XmpProperty(namespace, localName) }
            XmpElementRole.InsideProperty -> parent?.property
            else -> null
        }
        val isArrayItem = isRdf && localName == "li" && parent != null &&
                          parent.namespace == RDF_NAMESPACE && parent.localName in containers &&
                          parent.role == XmpElementRole.InsideProperty && parent.parent?.role == XmpElementRole.Property
        if (isArrayItem) {
            property?.let { it.itemCount++ }
        }

        for ([name, value] in tag.attributes) {
            if (name == XMLNS || name.startsWith("$XMLNS:")) {
                continue
            }
            val [attributeNamespace, attributeName] = resolve(name, prefixes, isAttribute = true)
            if (attributeNamespace == RDF_NAMESPACE || attributeNamespace == XML_NAMESPACE) {
                continue
            }
            when (role) {
                XmpElementRole.Description -> {
                    val key = attributeNamespace to attributeName
                    properties.getOrPut(key) { XmpProperty(attributeNamespace, attributeName) }.values += decodeEntities(value)
                }
                XmpElementRole.Property, XmpElementRole.InsideProperty -> property?.values?.add(decodeEntities(value))
                else -> Unit
            }
        }
        return XmpElement(namespace, localName, prefixes, role, property, parent)
    }

    private fun finish(element: XmpElement) {
        val value = element.text.toString().trim()
        if (value.isNotEmpty() && element.property != null) {
            element.property.values += value
        }
    }

    // An unprefixed attribute has no namespace; an unprefixed element takes the default one.
    private fun resolve(name: String,
                        prefixes: Map<String, String>,
                        isAttribute: Boolean = false): Pair<String, String> {
        val colon = name.indexOf(':')
        if (colon < 0) {
            return (if (isAttribute) "" else prefixes[""] ?: "") to name
        }
        val prefix = name.substring(0, colon)
        val namespace = if (prefix == "xml") XML_NAMESPACE else prefixes[prefix] ?: ""
        return namespace to name.substring(colon + 1)
    }

    private fun readTag(text: String,
                        start: Int): XmpTag? {
        var position = start + 1
        val nameStart = position
        while (position < text.length && text[position].isWhitespace() == false && text[position] != '/' && text[position] != '>') {
            position++
        }
        val name = text.substring(nameStart, position)
        if (name.isEmpty()) {
            return null
        }
        val attributes = mutableListOf<Pair<String, String>>()
        while (position < text.length) {
            while (position < text.length && text[position].isWhitespace()) {
                position++
            }
            if (position >= text.length) {
                return null
            }
            when {
                text.startsWith("/>", position) -> return XmpTag(name, attributes, selfClosing = true, end = position + 2)
                text[position] == '>' -> return XmpTag(name, attributes, selfClosing = false, end = position + 1)
            }
            val equals = text.indexOf('=', position)
            if (equals < 0) {
                return null
            }
            val attributeName = text.substring(position, equals).trim()
            var quote = equals + 1
            while (quote < text.length && text[quote].isWhitespace()) {
                quote++
            }
            if (quote >= text.length || (text[quote] != '"' && text[quote] != '\'')) {
                return null
            }
            val valueEnd = text.indexOf(text[quote], quote + 1)
            if (valueEnd < 0) {
                return null
            }
            attributes += attributeName to text.substring(quote + 1, valueEnd)
            position = valueEnd + 1
        }
        return null
    }

    private fun endOf(text: String,
                      terminator: String,
                      from: Int): Int {
        val end = text.indexOf(terminator, from)
        return if (end < 0) -1 else end + terminator.length
    }

    private fun decodeEntities(text: String): String {
        if (text.indexOf('&') < 0) {
            return text
        }
        return entityPattern.replace(text) {
            val entity = it.groupValues[1]
            when {
                entity.startsWith("#x") -> codePoint(entity.substring(2).toIntOrNull(16)) ?: it.value
                entity.startsWith("#") -> codePoint(entity.substring(1).toIntOrNull()) ?: it.value
                else -> entities[entity] ?: it.value
            }
        }
    }

    private fun codePoint(value: Int?): String? {
        if (value == null || Character.isValidCodePoint(value) == false) {
            return null
        }
        return String(Character.toChars(value))
    }

    // XMP is UTF-8 unless a byte-order mark says UTF-16.
    private fun decode(packet: ByteArray): String {
        if (packet.size >= 2 && packet[0] == 0xFE.toByte() && packet[1] == 0xFF.toByte()) {
            return String(packet, Charsets.UTF_16BE)
        }
        if (packet.size >= 2 && packet[0] == 0xFF.toByte() && packet[1] == 0xFE.toByte()) {
            return String(packet, Charsets.UTF_16LE)
        }
        return String(packet, Charsets.UTF_8)
    }

    // endregion Methods
}
