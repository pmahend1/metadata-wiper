package com.prateekmahendrakar.metadatawiper.verify

import android.media.MediaExtractor
import android.media.MediaFormat
import android.media.MediaMetadataRetriever
import android.os.SystemClock
import android.util.Log
import java.io.File
import java.io.IOException
import java.nio.ByteBuffer
import java.nio.channels.SeekableByteChannel
import kotlin.math.abs

/*
 * Proves a stripped video or audio file still demuxes to the same tracks, and a video still
 * gives a frame. It decodes one sync frame rather than the whole stream, which stays cheap even
 * for 4K. Removed tracks are timed metadata, which the platform hides or exposes with an
 * application MIME type, so only video and audio tracks are compared.
 */
class MediaDecodeVerifier(private val logsTimings: Boolean = false) {

    // region State

    private companion object {
        const val TAG = "MediaDecodeVerifier"
        const val MICROSECONDS_PER_SECOND = 1_000_000L
        const val BITS_PER_BYTE = 8L
        const val DURATION_TOLERANCE_US = 1_000L

        // Only for a track that doesn't state its largest sample; big enough for a 4K keyframe.
        const val FALLBACK_SAMPLE_BUFFER_SIZE = 8 * 1024 * 1024
    }

    // endregion State

    // region Methods

    fun verify(original: SeekableByteChannel,
               cleaned: File): DecodeCheck {
        val originalTracks = timed("Original tracks") { originalTracks(original) }
        if (originalTracks.isNullOrEmpty()) {
            return DecodeCheck.Skipped
        }

        val isCleanedReadable = try {
            withExtractor({ extractor -> timed("Cleaned tracks") { extractor.setDataSource(cleaned.path) } }) { extractor ->
                val cleanedTracks = tracksOf(extractor)
                matches(originalTracks, cleanedTracks, original.size() - cleaned.length()) && timed("First samples") { readsFirstSamples(extractor, cleanedTracks) }
            }
        } catch (_: IOException) {
            false
        } catch (_: IllegalArgumentException) {
            false
        }
        if (isCleanedReadable == false) {
            return DecodeCheck.Failed
        }

        if (originalTracks.none { it.isVideo }) {
            return DecodeCheck.Passed
        }
        if (timed("Cleaned frame") { hasFrame { it.setDataSource(cleaned.path) } }) {
            return DecodeCheck.Passed
        }

        // A codec this device can't decode gives no frame from either file, which proves nothing.
        val hasOriginalFrame = timed("Original frame") { hasFrame { it.setDataSource(ChannelMediaDataSource(original)) } }
        return if (hasOriginalFrame) DecodeCheck.Failed else DecodeCheck.Skipped
    }

    // Null when the platform can't demux the original, so the cleaned copy can't be held to it.
    private fun originalTracks(original: SeekableByteChannel): List<MediaTrack>? {
        return try {
            withExtractor({ it.setDataSource(ChannelMediaDataSource(original)) }) { tracksOf(it) }
        } catch (_: IOException) {
            null
        } catch (_: IllegalArgumentException) {
            null
        }
    }

    private fun <T> withExtractor(open: (MediaExtractor) -> Unit,
                                  block: (MediaExtractor) -> T): T {
        val extractor = MediaExtractor()
        try {
            open(extractor)
            return block(extractor)
        } finally {
            extractor.release()
        }
    }

    // Durations only, never names or values, and only in debuggable builds.
    private inline fun <T> timed(step: String,
                                 block: () -> T): T {
        if (logsTimings == false) {
            return block()
        }
        val start = SystemClock.elapsedRealtime()
        try {
            return block()
        } finally {
            Log.d(TAG, "$step: ${SystemClock.elapsedRealtime() - start} ms")
        }
    }

    private fun tracksOf(extractor: MediaExtractor): List<MediaTrack> {
        return (0 until extractor.trackCount).mapNotNull { index ->
            val format = extractor.getTrackFormat(index)
            val mimeType = format.getString(MediaFormat.KEY_MIME).orEmpty()
            if (mimeType.startsWith("video/") || mimeType.startsWith("audio/")) {
                MediaTrack(index = index,
                           mimeType = mimeType,
                           width = format.intOrNull(MediaFormat.KEY_WIDTH),
                           height = format.intOrNull(MediaFormat.KEY_HEIGHT),
                           sampleRate = format.intOrNull(MediaFormat.KEY_SAMPLE_RATE),
                           channelCount = format.intOrNull(MediaFormat.KEY_CHANNEL_COUNT),
                           durationUs = if (format.containsKey(MediaFormat.KEY_DURATION)) format.getLong(MediaFormat.KEY_DURATION) else null,
                           maxSampleSize = format.intOrNull(MediaFormat.KEY_MAX_INPUT_SIZE),
                           bitrate = format.intOrNull(MediaFormat.KEY_BIT_RATE))
            } else {
                null
            }
        }
    }

    private fun MediaFormat.intOrNull(key: String): Int? = if (containsKey(key)) getInteger(key) else null

    private fun matches(originals: List<MediaTrack>,
                        cleaned: List<MediaTrack>,
                        removedBytes: Long): Boolean {
        if (originals.size != cleaned.size) {
            return false
        }
        val isAudioOnly = originals.none { it.isVideo }
        return originals.zip(cleaned).all { (original, kept) ->
            val tolerance = if (isAudioOnly) DURATION_TOLERANCE_US + estimatedDurationUs(removedBytes, original.bitrate) else DURATION_TOLERANCE_US
            isSameTrack(original, kept, tolerance)
        }
    }

    /*
     * Without a Xing or VBRI frame, the platform estimates an MP3's duration from the file size
     * and the bitrate, so cutting a tag shortens it by as long as those bytes would play. Video
     * containers state their durations, so they get no such allowance.
     */
    private fun estimatedDurationUs(removedBytes: Long,
                                    bitrate: Int?): Long {
        if (bitrate == null || bitrate <= 0 || removedBytes <= 0) {
            return 0
        }
        return removedBytes * BITS_PER_BYTE * MICROSECONDS_PER_SECOND / bitrate
    }

    private fun isSameTrack(original: MediaTrack,
                            kept: MediaTrack,
                            durationToleranceUs: Long): Boolean {
        val sameShape = original.mimeType == kept.mimeType
                        && original.width == kept.width
                        && original.height == kept.height
                        && original.sampleRate == kept.sampleRate
                        && original.channelCount == kept.channelCount
        val originalDuration = original.durationUs
        val keptDuration = kept.durationUs
        if (originalDuration == null || keptDuration == null) {
            return sameShape && originalDuration == keptDuration
        }
        return sameShape && abs(originalDuration - keptDuration) <= durationToleranceUs
    }

    private fun readsFirstSamples(extractor: MediaExtractor,
                                  tracks: List<MediaTrack>): Boolean {
        return tracks.all { track ->
            extractor.selectTrack(track.index)
            val buffer = ByteBuffer.allocate(track.maxSampleSize ?: FALLBACK_SAMPLE_BUFFER_SIZE)
            val sampleSize = extractor.readSampleData(buffer, 0)
            extractor.unselectTrack(track.index)
            sampleSize >= 0
        }
    }

    private fun hasFrame(open: (MediaMetadataRetriever) -> Unit): Boolean {
        val retriever = MediaMetadataRetriever()
        return try {
            open(retriever)
            val frame = retriever.getFrameAtTime(0, MediaMetadataRetriever.OPTION_CLOSEST_SYNC)
            frame?.recycle()
            frame != null
        } catch (_: RuntimeException) {
            false
        } finally {
            retriever.release()
        }
    }

    // endregion Methods
}
