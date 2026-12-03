package com.prateekmahendrakar.metadatawiper.verify

import android.media.MediaFormat

// How much shorter the platform may say an audio track is once the removed bytes are gone.
object RemovedAudioDuration {

    // region State

    private const val MICROSECONDS_PER_SECOND = 1_000_000L
    private const val BITS_PER_BYTE = 8L
    private const val AMR_FRAME_US = 20_000L

    private val amrMimeTypes = setOf(MediaFormat.MIMETYPE_AUDIO_AMR_NB, MediaFormat.MIMETYPE_AUDIO_AMR_WB)

    // endregion State

    // region Methods

    fun allowanceUs(mimeType: String,
                    bitrate: Int?,
                    removedBytes: Long): Long {
        if (removedBytes <= 0) {
            return 0
        }
        // Android ignores AMR padding bits, so it can read the trailing data we drop as 20 ms frames.
        // The smallest frame is one byte, so each removed byte may have played as one.
        if (mimeType in amrMimeTypes) {
            return removedBytes * AMR_FRAME_US
        }
        return estimatedDurationUs(removedBytes, bitrate)
    }

    /*
     * Without a Xing or VBRI frame, the platform estimates an MP3's duration from the file size
     * and the bitrate, so cutting a tag shortens it by as long as those bytes would play. Video
     * containers state their durations, so they get no such allowance.
     */
    private fun estimatedDurationUs(removedBytes: Long,
                                    bitrate: Int?): Long {
        if (bitrate == null || bitrate <= 0) {
            return 0
        }
        return removedBytes * BITS_PER_BYTE * MICROSECONDS_PER_SECOND / bitrate
    }

    // endregion Methods
}
