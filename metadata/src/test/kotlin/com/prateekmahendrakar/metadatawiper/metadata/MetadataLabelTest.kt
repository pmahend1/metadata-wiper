package com.prateekmahendrakar.metadatawiper.metadata

import org.junit.Assert.assertEquals
import org.junit.Test
import java.lang.reflect.Modifier

class MetadataLabelTest {

    // region Methods

    // The app's label mapping walks `all`, so a constant left out of it would never get a translation.
    @Test
    fun listsEveryLabelOnce() {
        val constants = MetadataLabel::class.java.declaredFields
            .filter { Modifier.isStatic(it.modifiers) && it.type == String::class.java }
            .map { it.get(null) as String }
        assertEquals(constants.toSet(), MetadataLabel.all.toSet())
        assertEquals(MetadataLabel.all.size, MetadataLabel.all.toSet().size)
    }

    // endregion Methods
}
