package com.prateekmahendrakar.metadatawiper.metadata.pdf

import com.prateekmahendrakar.metadatawiper.metadata.MalformedFileException

/*
 * Loads indirect objects when they're asked for, through the cross-reference entries. An
 * offset that doesn't hold the object it should is tried relative to the `%PDF-` header (for
 * files with junk in front), then through a one-time scan of the whole file, and the document
 * is marked [repaired]. A reference to a number with no entry, or a free one, is null, as the
 * specification says.
 */
class PdfObjectResolver(private val input: PdfInput,
                        private val entries: Map<Int, PdfXrefEntry>,
                        private val headerOffset: Long) {

    // region State

    private val cache = lruMap<Int, PdfObject>(OBJECT_CACHE_SIZE)
    private val objectStreams = lruMap<Int, PdfObjectStream>(OBJECT_STREAM_CACHE_SIZE)
    private val loading = HashSet<Int>()
    private var scannedOffsets: Map<Int, PdfInUseEntry>? = null

    var repaired = false
        private set

    val objectNumbers: Set<Int>
        get() = entries.keys

    // Whether the file stores objects inside object streams, which a rewrite then does too.
    val hasCompressedObjects: Boolean by lazy { entries.values.any { it is PdfCompressedEntry } }

    private companion object {
        const val OBJECT_CACHE_SIZE = 1024
        const val OBJECT_STREAM_CACHE_SIZE = 4

        fun <K, V> lruMap(capacity: Int): LinkedHashMap<K, V> {
            return object : LinkedHashMap<K, V>(capacity, 0.75f, true) {
                override fun removeEldestEntry(eldest: MutableMap.MutableEntry<K, V>?): Boolean = size > capacity
            }
        }
    }

    // endregion State

    // region Methods

    // [value] itself, or the object it refers to, following chains of references.
    fun resolve(value: PdfObject?): PdfObject? {
        var current = value
        repeat(PdfLimits.MAX_REFERENCE_CHAIN) {
            val reference = current as? PdfReference ?: return current
            current = load(reference.number)
        }
        throw MalformedFileException("References chain more than ${PdfLimits.MAX_REFERENCE_CHAIN} deep")
    }

    fun entryOf(number: Int): PdfXrefEntry? = entries[number]

    // For /Length references: an integer object, read without following its own stream lengths.
    fun lengthOf(reference: PdfReference): Long? {
        val entry = entries[reference.number] as? PdfInUseEntry
        if (entry == null) {
            return (resolveCompressed(reference.number) as? PdfNumber)?.toLongOrNull()
        }
        return try {
            val found = PdfObjectParser(input).parseIndirectObject(entry.offset) { null }
            if (found.number == reference.number) (found.value as? PdfNumber)?.toLongOrNull() else null
        } catch (_: MalformedFileException) {
            null
        }
    }

    private fun load(number: Int): PdfObject? {
        cache[number]?.let { return it }
        if (loading.add(number) == false) {
            throw MalformedFileException("Object $number refers to itself while loading")
        }
        try {
            val value = when (val entry = entries[number]) {
                null, PdfFreeEntry -> PdfNull
                is PdfInUseEntry -> loadInUse(number, entry)
                is PdfCompressedEntry -> resolveCompressed(number) ?: PdfNull
            }
            cache[number] = value
            return value
        } finally {
            loading.remove(number)
        }
    }

    private fun loadInUse(number: Int,
                          entry: PdfInUseEntry): PdfObject {
        parseAt(number, entry.offset)?.let { return it }
        if (headerOffset > 0) {
            parseAt(number, entry.offset + headerOffset)?.let {
                repaired = true
                return it
            }
        }
        val scanned = scannedOffsets ?: PdfReconstructor(input).scanObjectOffsets().also { scannedOffsets = it }
        val offset = scanned[number]?.offset ?: throw MalformedFileException("Object $number isn't where the cross-reference says")
        val value = parseAt(number, offset) ?: throw MalformedFileException("Object $number can't be read")
        repaired = true
        return value
    }

    // The object at [offset] if it's the one numbered [number], or null.
    private fun parseAt(number: Int,
                        offset: Long): PdfObject? {
        if (offset < 0 || offset >= input.size) {
            return null
        }
        // A parser per object, because reading a /Length or an object stream can start another parse mid-way.
        return try {
            val found = PdfObjectParser(input).parseIndirectObject(offset, ::lengthOf)
            if (found.number == number) found.value else null
        } catch (_: MalformedFileException) {
            null
        }
    }

    private fun resolveCompressed(number: Int): PdfObject? {
        val entry = entries[number] as? PdfCompressedEntry ?: return null
        val objectStream = objectStream(entry.streamNumber)
        if (objectStream.numberAt(entry.index) != number) {
            throw MalformedFileException("Object stream ${entry.streamNumber} doesn't hold object $number at ${entry.index}")
        }
        return objectStream.objectAt(entry.index)
    }

    private fun objectStream(streamNumber: Int): PdfObjectStream {
        objectStreams[streamNumber]?.let { return it }
        // An object stream may not itself be compressed, so this never recurses into another object stream.
        val inUse = entries[streamNumber] as? PdfInUseEntry
                    ?: throw MalformedFileException("Object stream $streamNumber isn't stored as a plain object")
        val stream = loadInUse(streamNumber, inUse) as? PdfStream
                     ?: throw MalformedFileException("Object $streamNumber isn't an object stream")
        val objectStream = PdfObjectStream.read(input, stream, ::resolve)
        objectStreams[streamNumber] = objectStream
        return objectStream
    }

    // endregion Methods
}
