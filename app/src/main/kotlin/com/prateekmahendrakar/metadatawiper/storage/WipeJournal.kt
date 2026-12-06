package com.prateekmahendrakar.metadatawiper.storage

import java.io.File
import java.io.FileOutputStream
import java.io.IOException
import java.nio.file.Files
import java.nio.file.StandardCopyOption
import java.util.Properties

/*
 * Writes that a process kill could leave unfinished, one small file per entry. An entry is
 * written to a partial file and renamed over the old one, so a kill mid-write leaves the
 * previous version whole. In filesDir, because Android can clear the cache while the app isn't
 * running, which is when the journal matters.
 */
class WipeJournal(filesDir: File) {

    // region State

    private companion object {
        const val ENTRY_SUFFIX = ".entry"
        const val PARTIAL_SUFFIX = ".partial"

        const val KIND = "kind"
        const val TARGET_URI = "targetUri"
        const val DISPLAY_NAME = "displayName"
        const val EXPECTED_LENGTH = "expectedLength"
        const val KEPT_COPY = "keptCopy"
        const val MIME_TYPE = "mimeType"
        const val GRANT_URI = "grantUri"
    }

    private val directory = File(filesDir, "journal")

    // endregion State

    // region Methods

    // An entry that can't be read can't be settled either, so it's dropped along with partial writes.
    fun entries(): List<PendingWrite> {
        val files = directory.listFiles().orEmpty()
        files.filter { it.name.endsWith(PARTIAL_SUFFIX) }
             .forEach { it.delete() }

        val entries = mutableListOf<PendingWrite>()
        for (file in files.filter { it.name.endsWith(ENTRY_SUFFIX) }.sortedBy { it.lastModified() }) {
            val entry = read(file)
            if (entry == null) {
                file.delete()
            } else {
                entries += entry
            }
        }
        return entries
    }

    fun write(entry: PendingWrite) {
        directory.mkdirs()
        val partial = File(directory, entry.id + PARTIAL_SUFFIX)
        FileOutputStream(partial).use { output ->
            propertiesOf(entry).store(output, null)
            // Without a sync, a power cut after the rename could still leave an empty entry.
            output.fd.sync()
        }
        Files.move(partial.toPath(), fileFor(entry.id).toPath(), StandardCopyOption.REPLACE_EXISTING, StandardCopyOption.ATOMIC_MOVE)
    }

    fun remove(id: String) {
        fileFor(id).delete()
    }

    private fun fileFor(id: String): File = File(directory, id + ENTRY_SUFFIX)

    private fun propertiesOf(entry: PendingWrite): Properties {
        val properties = Properties()
        properties.setProperty(KIND, entry.kind.name)
        properties.setProperty(TARGET_URI, entry.targetUri)
        properties.setProperty(DISPLAY_NAME, entry.displayName)
        properties.setProperty(EXPECTED_LENGTH, entry.expectedLength.toString())
        entry.keptCopy?.let { properties.setProperty(KEPT_COPY, it) }
        entry.mimeType?.let { properties.setProperty(MIME_TYPE, it) }
        entry.grantUri?.let { properties.setProperty(GRANT_URI, it) }
        return properties
    }

    private fun read(file: File): PendingWrite? {
        val properties = Properties()
        try {
            file.inputStream().use { properties.load(it) }
        } catch (_: IOException) {
            return null
        } catch (_: IllegalArgumentException) {
            return null
        }
        val kind = PendingWriteKind.entries.firstOrNull { it.name == properties.getProperty(KIND) } ?: return null
        val targetUri = properties.getProperty(TARGET_URI) ?: return null
        val expectedLength = properties.getProperty(EXPECTED_LENGTH)?.toLongOrNull() ?: return null
        return PendingWrite(id = file.name.removeSuffix(ENTRY_SUFFIX),
                            kind = kind,
                            targetUri = targetUri,
                            displayName = properties.getProperty(DISPLAY_NAME).orEmpty(),
                            expectedLength = expectedLength,
                            keptCopy = properties.getProperty(KEPT_COPY),
                            mimeType = properties.getProperty(MIME_TYPE),
                            grantUri = properties.getProperty(GRANT_URI))
    }

    // endregion Methods
}
