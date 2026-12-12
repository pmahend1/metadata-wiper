package com.prateekmahendrakar.metadatawiper

import java.io.File

// Copies of the :metadata fixtures the :app tests use. Each test gets its own file, so one test's overwrite can't reach another's.
object Fixtures {

    // region Methods

    fun copy(name: String,
             directory: File,
             named: String = name): File {
        val file = File(directory, named)
        file.parentFile?.mkdirs()
        val input = checkNotNull(Fixtures::class.java.classLoader?.getResourceAsStream("fixtures/$name")) { "No fixture $name" }
        input.use { stream -> file.outputStream().use { stream.copyTo(it) } }
        return file
    }

    fun bytes(name: String): ByteArray {
        val input = checkNotNull(Fixtures::class.java.classLoader?.getResourceAsStream("fixtures/$name")) { "No fixture $name" }
        return input.use { it.readBytes() }
    }

    // endregion Methods
}
