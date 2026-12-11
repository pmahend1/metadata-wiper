package com.prateekmahendrakar.metadatawiper.ui

import android.app.Application
import com.prateekmahendrakar.metadatawiper.R
import com.prateekmahendrakar.metadatawiper.metadata.MetadataCategory
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment

@RunWith(RobolectricTestRunner::class)
class MetadataCategoryResourcesTest {

    // region State

    private val application: Application = RuntimeEnvironment.getApplication()

    private val cardCategories = listOf(MetadataCategory.Location,
                                        MetadataCategory.People,
                                        MetadataCategory.Device,
                                        MetadataCategory.DateTime,
                                        MetadataCategory.Thumbnail,
                                        MetadataCategory.EmbeddedMedia)

    // endregion State

    // region Methods

    @Test
    fun everyCategoryHasItsOwnLabel() {
        val labels = MetadataCategory.entries.map { application.getString(MetadataCategoryResources.label(it)) }

        assertTrue(labels.all { it.isNotBlank() })
        assertEquals(labels.size, labels.toSet().size)
    }

    @Test
    fun onlyCategoriesWithACardExplainThemselves() {
        val reasons = cardCategories.map { application.getString(checkNotNull(MetadataCategoryResources.reason(it))) }

        assertEquals(reasons.size, reasons.toSet().size)
        (MetadataCategory.entries - cardCategories.toSet()).forEach { assertNull("$it", MetadataCategoryResources.reason(it)) }
    }

    @Test
    fun categoriesWithACardHaveTheirOwnIconAndTheRestShareACamera() {
        val icons = (cardCategories + MetadataCategory.MediaInfo).map { MetadataCategoryResources.icon(it) }

        assertEquals(icons.size, icons.toSet().size)
        assertEquals(R.drawable.photo_camera_24px, MetadataCategoryResources.icon(MetadataCategory.Other))
        icons.forEach { assertTrue(application.resources.getResourceName(it).isNotEmpty()) }
    }

    // endregion Methods
}
