package com.prateekmahendrakar.metadatawiper.metadata.avi

import com.prateekmahendrakar.metadatawiper.metadata.MalformedFileException
import com.prateekmahendrakar.metadatawiper.metadata.MetadataItem
import com.prateekmahendrakar.metadatawiper.metadata.MetadataWarning
import com.prateekmahendrakar.metadatawiper.metadata.io.BinaryReader
import com.prateekmahendrakar.metadatawiper.metadata.io.BlankedRange
import com.prateekmahendrakar.metadatawiper.metadata.io.FileSpan
import com.prateekmahendrakar.metadatawiper.metadata.nal.BitmapInfo
import com.prateekmahendrakar.metadatawiper.metadata.nal.FrameFormat
import com.prateekmahendrakar.metadatawiper.metadata.nal.FrameStreamScanner
import com.prateekmahendrakar.metadatawiper.metadata.riff.RiffChunk
import com.prateekmahendrakar.metadatawiper.metadata.riff.RiffChunkReader

/*
 * Finds SEI user data in the video chunks of an AVI. Streams have to be added in header order
 * before `movi` is scanned, because a chunk names its stream by number ("00dc"). Any other codec
 * is noted as unchecked: DV carries the recording date in every frame, and Motion JPEG frames can
 * have their own EXIF.
 */
class AviVideoScanner(private val reader: BinaryReader,
                      private val riff: RiffChunkReader) {

    // region State

    private val frames = FrameStreamScanner(reader)
    private val formats = mutableMapOf<Int, FrameFormat>()
    private var streamCount = 0

    val blanked: List<BlankedRange>
        get() = frames.blanked

    val warnings: List<MetadataWarning>
        get() = frames.warnings

    private companion object {
        const val VIDEO = "vids"

        // DV with its sound interleaved in the frames, whose format chunk isn't a BITMAPINFOHEADER.
        const val INTERLEAVED_DV = "iavs"
        const val DV = "DV"
        const val RECORD_LIST = "rec "
        const val STREAM_NUMBER_SIZE = 2

        // Everything read from codec data is in its first few dozen bytes.
        const val MAX_FORMAT_SIZE = 256L
    }

    // endregion State

    // region Methods

    fun items(): List<MetadataItem> = frames.items()

    fun addStream(streamType: String,
                  format: RiffChunk?) {
        val number = streamCount++
        if (streamType == INTERLEAVED_DV) {
            frames.noteUnchecked(DV)
        }
        if (streamType != VIDEO) {
            return
        }
        val bitmapInfo = BitmapInfo(format?.let { start(it) } ?: ByteArray(0))
        val frameFormat = bitmapInfo.frameFormat
        when {
            bitmapInfo.holdsNoUserData -> Unit
            frameFormat == null -> frames.noteUnchecked(bitmapInfo.codecName)
            else -> formats[number] = frameFormat
        }
    }

    // Players skip over damage in `movi`, so it's reported as unchecked video rather than refusing the file.
    fun scan(movie: RiffChunk) {
        if (formats.isEmpty()) {
            return
        }
        try {
            scanChunks(movie)
        } catch (_: MalformedFileException) {
            formats.values.forEach { frames.noteUnchecked(it.codec.displayName) }
        }
    }

    private fun scanChunks(list: RiffChunk) {
        riff.forEachChild(list) { chunk ->
            if (riff.isList(chunk, RECORD_LIST)) {
                scanChunks(chunk)
            } else {
                formats[chunk.fourCc.take(STREAM_NUMBER_SIZE).toIntOrNull()]?.let {
                    frames.scan(it, FileSpan(chunk.dataStart, chunk.dataStart + chunk.dataLength))
                }
            }
        }
    }

    private fun start(format: RiffChunk): ByteArray {
        reader.seek(format.dataStart)
        return reader.readBytes(minOf(format.dataLength, MAX_FORMAT_SIZE).toInt())
    }

    // endregion Methods
}
