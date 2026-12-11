package com.prateekmahendrakar.metadatawiper

import android.os.ParcelFileDescriptor
import org.robolectric.annotation.Implementation
import org.robolectric.annotation.Implements
import org.robolectric.shadows.ShadowParcelFileDescriptor
import java.io.FileDescriptor
import java.util.Collections
import java.util.WeakHashMap

/* Robolectric backs every descriptor, pipes included, with a file, so each one reports a size. This
   reports none for descriptors marked as streams, the way a cloud provider's pipe does. A descriptor
   that ContentResolver wraps shares the same file, so the mark carries over. */
@Implements(ParcelFileDescriptor::class)
class ShadowStreamingDescriptor : ShadowParcelFileDescriptor() {

    // region State

    companion object {
        private val streams = Collections.synchronizedSet(Collections.newSetFromMap(WeakHashMap<FileDescriptor, Boolean>()))

        fun markStreaming(descriptor: ParcelFileDescriptor) {
            streams += descriptor.fileDescriptor
        }
    }

    // endregion State

    // region Methods

    @Implementation
    override fun getStatSize(): Long = if (fileDescriptor in streams) -1L else super.getStatSize()

    // endregion Methods
}
