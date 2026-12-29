package com.prateekmahendrakar.metadatawiper.metadata.mpeg

import com.prateekmahendrakar.metadatawiper.metadata.MetadataWarning
import com.prateekmahendrakar.metadatawiper.metadata.MetadataWarningKind
import com.prateekmahendrakar.metadatawiper.metadata.UnsupportedFileException
import com.prateekmahendrakar.metadatawiper.metadata.UnsupportedReason
import com.prateekmahendrakar.metadatawiper.metadata.io.BinaryReader
import com.prateekmahendrakar.metadatawiper.metadata.nal.AnnexBNalSplitter
import com.prateekmahendrakar.metadatawiper.metadata.nal.SeiBlanker
import com.prateekmahendrakar.metadatawiper.metadata.nal.StreamUserData
import com.prateekmahendrakar.metadatawiper.metadata.nal.VideoCodec
import java.util.Locale

/*
 * Works out what a transport stream (TS, M2TS, AVCHD .MTS) holds. The container's own metadata is
 * the broadcast tables, which name the channel and its programs (see BroadcastTables). Camcorders
 * write the recording date, time and GPS into SEI user data in the H.264 or HEVC stream, every
 * group of pictures. Both are blanked where they are, so nothing moves. Finding user data means
 * reading the whole video stream, so the scan samples the first few megabytes and only goes on
 * through it when they hold some. Both repeat from the start of a file, so one whose sample has
 * neither isn't read on.
 *
 * Other video codecs carry their own user data this doesn't read (MPEG-2 `user_data`), so a
 * stream of one fails the file. Audio and subtitles are kept. Streams of a type this doesn't
 * know are kept with a warning. So are KLV, which drones use for telemetry, private streams whose
 * descriptors don't name a known codec, and packets no program lists.
 */
class TransportStreamPlanner(private val reader: BinaryReader) {

    // region State

    private val userData = StreamUserData()
    private val blanker = SeiBlanker(userData)

    private val parsedVideo = mapOf(0x1B to VideoCodec.H264, 0x20 to VideoCodec.H264, 0x24 to VideoCodec.Hevc)

    // MPEG-1/2 and MPEG-4 Part 2 video, VC-1, AVS, Dirac, VVC and auxiliary or SVC video.
    private val unparsedVideo = setOf(0x01, 0x02, 0x10, 0x1E, 0x1F, 0x33, 0x42, 0xD1, 0xEA)

    // Audio (MPEG, AAC, LPCM, AC-3, DTS, TrueHD), subtitles and Blu-ray graphics, and SCTE-35 cues.
    private val keptTypes = setOf(0x03, 0x04, 0x0F, 0x11, 0x1C, 0x2D, 0x2E, 0x80, 0x81, 0x82, 0x83, 0x84,
                                  0x85, 0x86, 0x87, 0x90, 0x91, 0x92, 0xA1, 0xA2)

    private companion object {
        const val KLV = "KLV"

        // The type for anything the standard has no type for: often sound or subtitles, but telemetry too.
        const val PRIVATE_DATA = 0x06
    }

    // endregion State

    // region Methods

    fun plan(): TransportStreamPlan {
        val packets = TransportPacketReader(reader)
        val programMaps = ProgramMapReader(packets)
        val streams = programMaps.read()

        val unparsed = streams.firstOrNull { it.streamType in unparsedVideo }
        if (unparsed != null) {
            throw UnsupportedFileException(UnsupportedReason.InStreamMetadata, "Stream type ${hex(unparsed.streamType)} can hold user data that isn't read")
        }
        val video = streams.filter { it.streamType in parsedVideo }.associate { stream ->
            val codec = parsedVideo.getValue(stream.streamType)
            stream.pid to VideoPesStream(stream.pid, AnnexBNalSplitter(codec) { blanker.blank(codec, it) })
        }
        val tables = BroadcastTables(programMaps.programPids)
        scan(packets, video, tables)

        val warnings = mutableListOf<MetadataWarning>()
        val unknown = streams.filterNot { isKnown(it) }
        if (unknown.isNotEmpty()) {
            warnings += MetadataWarning(MetadataWarningKind.UnknownTracksKept, unknown.map { if (it.label == StreamLabel.Klv) KLV else hex(it.streamType) }.distinct())
        }
        if (tables.unlistedBytes > 0) {
            warnings += MetadataWarning(MetadataWarningKind.UnreferencedDataKept, listOf(tables.unlistedBytes.toString()))
        }
        return TransportStreamPlan(userData.items() + tables.items(), warnings, (blanker.blanked + tables.blanked).sortedBy { it.span.start })
    }

    private fun scan(packets: TransportPacketReader,
                     video: Map<Int, VideoPesStream>,
                     tables: BroadcastTables) {
        var readsVideo = true
        packets.read { packet ->
            tables.visit(packet)
            val stream = if (readsVideo) video[packet.pid] else null
            if (stream != null && packet.hasPayload) {
                if (packet.isScrambled) {
                    throw UnsupportedFileException(UnsupportedReason.Encrypted, "Video PID ${packet.pid} is scrambled")
                }
                stream.feed(packet)
            }
            if (packet.fileOffset >= AnnexBNalSplitter.USER_DATA_SAMPLE_SIZE && userData.hasMessages == false && video.values.none { it.isCollecting }) {
                readsVideo = false
            }
            readsVideo || tables.hasFindings
        }
        if (readsVideo) {
            video.values.forEach { it.finish() }
        }
    }

    private fun isKnown(stream: ElementaryStream): Boolean {
        return when {
            stream.label == StreamLabel.Klv -> false
            stream.streamType == PRIVATE_DATA -> stream.label == StreamLabel.KnownMedia
            else -> stream.streamType in keptTypes || stream.streamType in parsedVideo
        }
    }

    private fun hex(streamType: Int): String = String.format(Locale.ROOT, "0x%02X", streamType)

    // endregion Methods
}
