package com.prateekmahendrakar.metadatawiper.metadata.nal

import com.prateekmahendrakar.metadatawiper.metadata.MalformedFileException
import com.prateekmahendrakar.metadatawiper.metadata.MetadataItem
import com.prateekmahendrakar.metadatawiper.metadata.MetadataWarning
import com.prateekmahendrakar.metadatawiper.metadata.MetadataWarningKind
import com.prateekmahendrakar.metadatawiper.metadata.io.BinaryReader
import com.prateekmahendrakar.metadatawiper.metadata.io.BlankedRange
import com.prateekmahendrakar.metadatawiper.metadata.io.FileSpan

/*
 * Finds SEI user data in the H.264 and HEVC frames of a container that stores one frame per
 * block or chunk (Matroska, AVI). A camcorder clip remuxed into one keeps its recording date and
 * GPS there. Video that can't be checked is collected into a warning, so the rest of the file
 * can still be cleaned without claiming more than was done.
 *
 * Length-prefixed frames cost a few bytes per NAL unit. Frames with start codes have to be read
 * whole, so those are sampled as TransportStreamPlanner does: past the first few megabytes, they're
 * only read on when user data was found.
 */
class FrameStreamScanner(private val reader: BinaryReader) {

    // region State

    private val userData = StreamUserData()
    private val blanker = SeiBlanker(userData)
    private val configurations = DecoderConfigurationScanner(reader, blanker)
    private val uncheckedCodecs = linkedSetOf<String>()
    private var startCodeBytesRead = 0L

    val blanked: List<BlankedRange>
        get() = blanker.blanked

    val warnings: List<MetadataWarning>
        get() = if (uncheckedCodecs.isEmpty()) emptyList() else listOf(MetadataWarning(MetadataWarningKind.VideoStreamNotChecked, uncheckedCodecs.toList()))

    private companion object {
        const val CHUNK_SIZE = 64 * 1024
        const val START_CODE_SIZE = 4

        // User data starts with a 16-byte UUID, so a smaller frame (AVI writes empty ones for repeats) can't hold any.
        const val MIN_FRAME_SIZE = 16
    }

    // endregion State

    // region Methods

    fun items(): List<MetadataItem> = userData.items()

    fun noteUnchecked(codecName: String) {
        uncheckedCodecs += codecName
    }

    // The codec data stored beside the frames.
    fun scanConfiguration(codec: VideoCodec,
                          record: FileSpan) {
        try {
            configurations.scan(codec, record)
        } catch (_: MalformedFileException) {
            noteUnchecked(codec.displayName)
        }
    }

    fun scan(format: FrameFormat,
             frame: FileSpan) {
        if (frame.length < MIN_FRAME_SIZE) {
            return
        }
        try {
            if (format.lengthSize == null) {
                scanStartCodes(format.codec, frame)
            } else {
                scanLengthPrefixed(format.codec, format.lengthSize, frame)
            }
        } catch (_: MalformedFileException) {
            noteUnchecked(format.codec.displayName)
        }
    }

    // Some muxers copy frames with start codes beside a configuration that promises lengths.
    private fun scanLengthPrefixed(codec: VideoCodec,
                                   lengthSize: Int,
                                   frame: FileSpan) {
        try {
            LengthPrefixedNalScanner(reader, codec, lengthSize, blanker).scan(frame)
        } catch (_: MalformedFileException) {
            scanStartCodes(codec, frame)
        }
    }

    private fun scanStartCodes(codec: VideoCodec,
                               frame: FileSpan) {
        if (startCodeBytesRead >= AnnexBNalSplitter.USER_DATA_SAMPLE_SIZE && userData.hasMessages == false) {
            return
        }
        reader.seek(frame.start)
        if (DecoderConfiguration.startsWithStartCode(reader.readBytes(START_CODE_SIZE)) == false) {
            throw MalformedFileException("Video frame at offset ${frame.start} doesn't start with a start code")
        }
        val splitter = AnnexBNalSplitter(codec) { blanker.blank(codec, it) }
        reader.seek(frame.start)
        var position = frame.start
        while (position < frame.end) {
            val chunk = reader.readBytes(minOf(frame.end - position, CHUNK_SIZE.toLong()).toInt())
            splitter.feed(chunk, 0, chunk.size, position)
            position += chunk.size
        }
        splitter.finish()
        startCodeBytesRead += frame.length
    }

    // endregion Methods
}
