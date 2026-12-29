package com.prateekmahendrakar.metadatawiper.metadata

import com.prateekmahendrakar.metadatawiper.metadata.avi.AviHandler
import com.prateekmahendrakar.metadatawiper.metadata.ebml.EbmlBuilder
import com.prateekmahendrakar.metadatawiper.metadata.ebml.EbmlBuilder.element
import com.prateekmahendrakar.metadatawiper.metadata.ebml.EbmlBuilder.master
import com.prateekmahendrakar.metadatawiper.metadata.ebml.EbmlBuilder.unsigned
import com.prateekmahendrakar.metadatawiper.metadata.ebml.EbmlId
import com.prateekmahendrakar.metadatawiper.metadata.io.ByteArrayChannel
import com.prateekmahendrakar.metadatawiper.metadata.isobmff.TestBoxes.box
import com.prateekmahendrakar.metadatawiper.metadata.isobmff.TestBoxes.concat
import com.prateekmahendrakar.metadatawiper.metadata.isobmff.TestBoxes.cString
import com.prateekmahendrakar.metadatawiper.metadata.isobmff.TestBoxes.fullBox
import com.prateekmahendrakar.metadatawiper.metadata.isobmff.TestBoxes.u16
import com.prateekmahendrakar.metadatawiper.metadata.isobmff.TestBoxes.u32
import com.prateekmahendrakar.metadatawiper.metadata.matroska.MatroskaHandler
import com.prateekmahendrakar.metadatawiper.metadata.movie.IsoMediaHandler
import com.prateekmahendrakar.metadatawiper.metadata.movie.MovieBuilder
import com.prateekmahendrakar.metadatawiper.metadata.movie.MovieTestTrack
import com.prateekmahendrakar.metadatawiper.metadata.mpeg.TransportStreamBuilder
import com.prateekmahendrakar.metadatawiper.metadata.mpeg.TransportStreamHandler
import com.prateekmahendrakar.metadatawiper.metadata.nal.SeiTestData.annexB
import com.prateekmahendrakar.metadatawiper.metadata.nal.SeiTestData.bitmapInfo
import com.prateekmahendrakar.metadatawiper.metadata.nal.SeiTestData.decoderConfiguration
import com.prateekmahendrakar.metadatawiper.metadata.nal.SeiTestData.lengthPrefixed
import com.prateekmahendrakar.metadatawiper.metadata.nal.SeiTestData.sei
import com.prateekmahendrakar.metadatawiper.metadata.nal.SeiTestData.slice
import com.prateekmahendrakar.metadatawiper.metadata.nal.SeiTestData.userData
import com.prateekmahendrakar.metadatawiper.metadata.nal.SeiTestData.vendorUuid
import com.prateekmahendrakar.metadatawiper.metadata.nal.SeiTestData.visualEntryExtras
import com.prateekmahendrakar.metadatawiper.metadata.nal.VideoCodec
import com.prateekmahendrakar.metadatawiper.metadata.riff.RiffBuilder.chunk
import com.prateekmahendrakar.metadatawiper.metadata.riff.RiffBuilder.list
import com.prateekmahendrakar.metadatawiper.metadata.riff.RiffBuilder.riff
import org.junit.Assert.assertThrows
import org.junit.Test

// A marker in every place a video can hold metadata: headers, the stream itself, padding and leftovers.
class VideoMarkerTest {

    // region State

    private val marker = MarkerHarness.bytes

    private val note = userData(vendorUuid, marker)

    // An `hvcC` record with one array of one prefix SEI unit, which is where ffmpeg puts x265's settings.
    private val hevcConfigurationWithNote = sei(VideoCodec.Hevc, note).let { unit ->
        decoderConfiguration(VideoCodec.Hevc, 4).copyOf(22) + concat(byteArrayOf(1, 39), u16(1), u16(unit.size), unit)
    }

    // Decoder configurations and frames that can't be read to the end. The marker reads as a count and a length that don't fit.
    private val damagedHevc = decoderConfiguration(VideoCodec.Hevc, 4).let { configuration ->
        mapOf("damaged configuration" to (configuration.copyOf(22) + 1 + marker to picture(VideoCodec.Hevc)),
              "oversized configuration" to (configuration.copyOf(22) + marker + ByteArray(1024 * 1024) to picture(VideoCodec.Hevc)),
              "oversized user data" to (configuration to lengthPrefixed(4, sei(VideoCodec.Hevc, note) + ByteArray(1024 * 1024))),
              "bytes after the last unit" to (configuration to lengthPrefixed(4, slice(VideoCodec.Hevc, 0x41) + marker) + ByteArray(2)))
    }

    private fun picture(codec: VideoCodec): ByteArray = lengthPrefixed(4, slice(codec, 0x41))

    private fun pictureWithNote(codec: VideoCodec): ByteArray = lengthPrefixed(4, sei(codec, note), slice(codec, 0x41))

    // endregion State

    // region MP4 and MOV

    @Test
    fun cleansMovies() {
        val harness = MarkerHarness(IsoMediaHandler(FileFormat.Mp4))
        fun track(sample: ByteArray = picture(VideoCodec.H264),
                  extras: ByteArray = visualEntryExtras(VideoCodec.H264, 4),
                  format: String = "avc1",
                  minfExtras: List<ByteArray> = emptyList()): MovieTestTrack {
            return MovieTestTrack("vide", format, listOf(listOf(sample)), sampleEntryExtras = extras, minfExtras = minfExtras)
        }
        fun file(track: MovieTestTrack = track(),
                 change: MovieBuilder.() -> Unit = {}): ByteArray = MovieBuilder(listOf(track)).apply(change).build().bytes

        fun dataReference(entry: ByteArray): ByteArray = file(track(minfExtras = listOf(box("dinf", fullBox("dref", 0, 0, u32(1), entry)))))
        fun entryChild(child: ByteArray): ByteArray = file(track(extras = visualEntryExtras(VideoCodec.H264, 4) + child))
        harness.assertRemoved(mapOf("user data" to file { moovExtras = listOf(box("udta", box("name", marker))) },
                                    "content credentials" to file { topLevelExtras = listOf(box("uuid", ByteArray(16) { 7 }, marker)) },
                                    "event message" to file { topLevelExtras = listOf(fullBox("emsg", 0, 0, cString("urn:id3"), marker)) },
                                    "padding box" to file { topLevelExtras = listOf(box("free", marker)) },
                                    "data no track uses" to file { unreferencedMedia = marker },
                                    "after the last box" to file { trailing = ByteArray(8) { 1 } + marker },
                                    "H.264 stream" to file(track(pictureWithNote(VideoCodec.H264))),
                                    "HEVC stream" to file(track(pictureWithNote(VideoCodec.Hevc), visualEntryExtras(VideoCodec.Hevc, 4), "hvc1")),
                                    "HEVC configuration" to file(track(picture(VideoCodec.Hevc), ByteArray(70) + box("hvcC", hevcConfigurationWithNote), "hvc1")),
                                    "file path in a data reference" to dataReference(fullBox("alis", 0, 1, marker)),
                                    "web address in a data reference" to dataReference(fullBox("url ", 0, 1, cString(MarkerHarness.TEXT))),
                                    "user data in a sample entry" to entryChild(box("udta", marker)),
                                    "vendor box in a sample entry" to entryChild(box("uuid", ByteArray(16) { 7 }, marker)),
                                    "padding in a sample entry" to entryChild(box("free", marker))))
    }

    @Test
    fun saysWhichMovieStreamWasntChecked() {
        val harness = MarkerHarness(IsoMediaHandler(FileFormat.Mp4))
        val names = mapOf("mp4v" to "mp4v", "jpeg" to "jpeg", "apch" to "apch", "dvc " to "dvc", "avc1" to "H.264", "hvc1" to "HEVC")
        for ([format, name] in names) {
            val track = MovieTestTrack("vide", format, listOf(listOf(marker)), sampleEntryExtras = ByteArray(70))
            harness.assertWarned(mapOf(format to MovieBuilder(listOf(track)).build().bytes),
                                 MetadataWarning(MetadataWarningKind.VideoStreamNotChecked, listOf(name)))
        }
    }

    // A movie whose stream can't be read is refused rather than cleaned in part.
    @Test
    fun refusesMoviesWithADamagedStream() {
        for ([name, damaged] in damagedHevc) {
            val [configuration, sample] = damaged
            val track = MovieTestTrack("vide", "hvc1", listOf(listOf(sample)), sampleEntryExtras = ByteArray(70) + box("hvcC", configuration))
            val input = MovieBuilder(listOf(track)).build().bytes
            assertThrows(name, MalformedFileException::class.java) { IsoMediaHandler(FileFormat.Mp4).inspect(ByteArrayChannel(input)) }
        }
    }

    // endregion MP4 and MOV

    // region MKV and AVI

    @Test
    fun cleansMatroska() {
        val harness = MarkerHarness(MatroskaHandler(FileFormat.Matroska))
        fun track(codecId: String = "V_MPEG4/ISO/AVC",
                  configuration: ByteArray = decoderConfiguration(VideoCodec.H264, 4)): ByteArray {
            return master(EbmlId.TRACKS, master(EbmlId.TRACK_ENTRY,
                                                unsigned(EbmlId.TRACK_NUMBER, 1),
                                                unsigned(EbmlId.TRACK_TYPE, 1),
                                                EbmlBuilder.text(EbmlId.CODEC_ID, codecId),
                                                element(EbmlId.CODEC_PRIVATE, configuration)))
        }
        fun block(id: Long,
                  frame: ByteArray): ByteArray = element(id, byteArrayOf(0x81.toByte(), 0, 0, 0) + frame)

        fun file(vararg children: ByteArray): ByteArray = EbmlBuilder.header("matroska") + master(EbmlId.SEGMENT, *children)

        val padding = element(EbmlId.VOID, marker)
        val avc = track()
        val hevc = "V_MPEGH/ISO/HEVC"
        val cluster = master(EbmlId.CLUSTER, block(EbmlId.SIMPLE_BLOCK, picture(VideoCodec.H264)))
        val group = master(EbmlId.BLOCK_GROUP, block(EbmlId.BLOCK, picture(VideoCodec.H264)), padding)
        val cuePoint = master(0xBBL, unsigned(0xB3L, 0), master(0xB7L, unsigned(0xF7L, 1), unsigned(0xF1L, 0), padding))
        val startCodeConfiguration = annexB(sei(VideoCodec.H264, note))
        val font = master(EbmlId.ATTACHED_FILE,
                          EbmlBuilder.text(EbmlId.FILE_MEDIA_TYPE, "font/ttf"),
                          element(EbmlId.FILE_DATA, ByteArray(8)),
                          element(0x4F4FL, marker))
        val seek = master(EbmlId.SEEK_HEAD, master(EbmlId.SEEK, unsigned(EbmlId.SEEK_POSITION, 0)), element(0x4F4FL, marker))
        harness.assertRemoved(mapOf("tags" to file(avc, cluster, master(EbmlId.TAGS, element(0x4F4FL, marker))),
                                    "unknown element" to file(avc, cluster, element(0x4F4FL, marker)),
                                    "padding" to file(avc, cluster, padding),
                                    "padding in the file header" to master(EbmlId.EBML, EbmlBuilder.text(0x4282L, "matroska"), padding) + master(EbmlId.SEGMENT, avc, cluster),
                                    "padding in a block group" to file(avc, master(EbmlId.CLUSTER, group)),
                                    "padding in the index" to file(avc, cluster, master(EbmlId.CUES, padding, cuePoint)),
                                    "unknown element beside a font" to file(avc, cluster, master(EbmlId.ATTACHMENTS, font)),
                                    "unknown element in the seek index" to file(seek, avc, cluster),
                                    "after the segment" to file(avc, cluster) + marker,
                                    "H.264 stream" to file(avc, master(EbmlId.CLUSTER, block(EbmlId.SIMPLE_BLOCK, pictureWithNote(VideoCodec.H264)))),
                                    "HEVC configuration" to file(track(hevc, hevcConfigurationWithNote), master(EbmlId.CLUSTER, block(EbmlId.SIMPLE_BLOCK, picture(VideoCodec.Hevc)))),
                                    "configuration with start codes" to file(track(configuration = startCodeConfiguration),
                                                                             master(EbmlId.CLUSTER, block(EbmlId.SIMPLE_BLOCK, annexB(slice(VideoCodec.H264, 0x41)))))))

        val unknown = element(0x4F4FL, marker)
        val unknownKept = MetadataWarning(MetadataWarningKind.UnknownElementsKept, listOf("0x4F4F"))
        harness.assertWarned(mapOf("block group" to file(avc, master(EbmlId.CLUSTER, master(EbmlId.BLOCK_GROUP, block(EbmlId.BLOCK, picture(VideoCodec.H264)), unknown))),
                                   "index" to file(avc, cluster, master(EbmlId.CUES, master(0xBBL, unknown))),
                                   "file header" to master(EbmlId.EBML, EbmlBuilder.text(0x4282L, "matroska"), unknown) + master(EbmlId.SEGMENT, avc, cluster)),
                             unknownKept)
        harness.assertWarned(damagedHevc.mapValues { [_, damaged] ->
                                 file(track(hevc, damaged.first), master(EbmlId.CLUSTER, block(EbmlId.SIMPLE_BLOCK, damaged.second)))
                             },
                             MetadataWarning(MetadataWarningKind.VideoStreamNotChecked, listOf("HEVC")))
        harness.assertWarned(mapOf("damaged index" to file(avc, cluster, element(EbmlId.CUES, ByteArray(4) + marker))),
                             MetadataWarning(MetadataWarningKind.UnknownElementsKept, listOf("0x1C53BB6B")))
    }

    @Test
    fun cleansAvi() {
        val harness = MarkerHarness(AviHandler())
        val frame = annexB(slice(VideoCodec.H264, 0x41))
        fun file(movie: ByteArray = list("movi", chunk("00dc", frame)),
                 codecData: ByteArray = ByteArray(0),
                 more: ByteArray = ByteArray(0),
                 fourCc: String = "H264"): ByteArray {
            val stream = list("strl", chunk("strh", "vids$fourCc".toByteArray() + ByteArray(48)), chunk("strf", bitmapInfo(fourCc)), codecData)
            return riff("AVI ", list("hdrl", chunk("avih", ByteArray(56)), stream), movie, more)
        }
        val junk = chunk("JUNK", marker)
        harness.assertRemoved(mapOf("unknown chunk" to file(more = chunk("ABCD", marker)),
                                    "unknown list" to file(more = list("ABCD", chunk("EFGH", marker))),
                                    "padding chunk" to file(more = junk),
                                    "padding among the frames" to file(list("movi", chunk("00dc", frame), junk)),
                                    "padding among unchecked frames" to file(list("movi", junk, list("rec ", junk, chunk("00dc", frame))), fourCc = "I420"),
                                    "after the file" to file() + marker,
                                    "H.264 stream" to file(list("movi", chunk("00dc", annexB(sei(VideoCodec.H264, note), slice(VideoCodec.H264, 0x41)))))))
        harness.assertWarned(mapOf("codec data" to file(codecData = chunk("strd", marker))),
                             MetadataWarning(MetadataWarningKind.UnknownElementsKept, listOf("strd")))
        harness.assertWarned(mapOf("unknown chunk among the frames" to file(list("movi", chunk("ABCD", marker), chunk("00dc", frame)))),
                             MetadataWarning(MetadataWarningKind.UnknownElementsKept, listOf("ABCD")))
        harness.assertWarned(mapOf("damaged movie list" to file(list("movi", chunk("00dc", frame), marker), fourCc = "I420")),
                             MetadataWarning(MetadataWarningKind.UnknownElementsKept, listOf("movi")))
    }

    // endregion MKV and AVI

    // region TS

    @Test
    fun cleansTransportStreams() {
        val harness = MarkerHarness(TransportStreamHandler())
        fun file(unit: ByteArray = annexB(slice(VideoCodec.H264, 0x41)),
                 change: TransportStreamBuilder.() -> Unit = {}): ByteArray = TransportStreamBuilder().apply(change).build(listOf(unit))

        fun table(pid: Int): ByteArray = file { tablePids = listOf(pid); tableText = marker }
        harness.assertRemoved(mapOf("channel name" to table(0x11),
                                    "recorder's program details" to table(0x1F),
                                    "null packet" to table(TransportStreamBuilder.NULL_PID),
                                    "H.264 stream" to file(annexB(sei(VideoCodec.H264, note), slice(VideoCodec.H264, 0x41)))))
        harness.assertWarned(mapOf("packets no program uses" to table(0x500)),
                             MetadataWarning(MetadataWarningKind.UnreferencedDataKept, listOf((2 * 188).toString())))
    }

    // endregion TS
}
