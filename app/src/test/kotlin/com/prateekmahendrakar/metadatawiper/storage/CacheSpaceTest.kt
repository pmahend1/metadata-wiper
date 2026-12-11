package com.prateekmahendrakar.metadatawiper.storage

import android.app.Application
import android.os.storage.StorageManager
import com.prateekmahendrakar.metadatawiper.ShadowStorageSpace
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment
import org.robolectric.annotation.Config

@RunWith(RobolectricTestRunner::class)
@Config(shadows = [ShadowStorageSpace::class])
class CacheSpaceTest {

    // region State

    private val application: Application = RuntimeEnvironment.getApplication()
    private val space = CacheSpace(application.getSystemService(StorageManager::class.java), application.cacheDir)

    // endregion State

    // region Methods

    @After
    fun tearDown() {
        ShadowStorageSpace.reset()
    }

    @Test
    fun spaceComesFromTheVolumeAndFallsBackToTheDirectory() {
        ShadowStorageSpace.allocatableBytes = 5_000

        assertEquals(5_000L, space.allocatable())
        assertTrue(space.reserve(4_000))
        assertFalse(space.reserve(Long.MAX_VALUE))
        assertEquals(listOf(4_000L), ShadowStorageSpace.allocated)
    }

    @Test
    fun withoutAVolumeTheDirectoryIsMeasured() {
        ShadowStorageSpace.isUnavailable = true

        assertEquals(application.cacheDir.usableSpace, space.allocatable())
        assertTrue(space.reserve(1))
        assertFalse(space.reserve(Long.MAX_VALUE))
    }

    // endregion Methods
}
