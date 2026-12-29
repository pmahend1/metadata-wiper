package com.prateekmahendrakar.metadatawiper.metadata.io

import org.junit.Assert.assertEquals
import org.junit.Test

class FileSpanTest {

    // region Methods

    @Test
    fun findsWhatNothingUses() {
        val container = FileSpan(10, 50)
        val used = listOf(FileSpan(0, 12), FileSpan(20, 30), FileSpan(40, 45), FileSpan(60, 70))
        assertEquals(listOf(FileSpan(12, 20), FileSpan(30, 40), FileSpan(45, 50)), FileSpan.gaps(container, used))
        assertEquals(listOf(container), FileSpan.gaps(container, emptyList()))
        assertEquals(emptyList<FileSpan>(), FileSpan.gaps(container, listOf(FileSpan(0, 60))))
    }

    @Test
    fun slicesAcrossPieces() {
        val pieces = listOf(FileSpan(100, 110), FileSpan(200, 205), FileSpan(300, 320))
        assertEquals(listOf(FileSpan(108, 110), FileSpan(200, 205), FileSpan(300, 303)), FileSpan.slice(pieces, 8, 18))
        assertEquals(listOf(FileSpan(201, 203)), FileSpan.slice(pieces, 11, 13))
        assertEquals(emptyList<FileSpan>(), FileSpan.slice(pieces, 5, 5))
    }

    // endregion Methods
}
