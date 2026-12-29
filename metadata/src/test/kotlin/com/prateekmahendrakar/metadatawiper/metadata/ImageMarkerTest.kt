package com.prateekmahendrakar.metadatawiper.metadata

import com.prateekmahendrakar.metadatawiper.metadata.bmp.BmpHandler
import com.prateekmahendrakar.metadatawiper.metadata.gif.GifHandler
import com.prateekmahendrakar.metadatawiper.metadata.heif.HeifBuilder
import com.prateekmahendrakar.metadatawiper.metadata.heif.HeifHandler
import com.prateekmahendrakar.metadatawiper.metadata.heif.HeifTestItem
import com.prateekmahendrakar.metadatawiper.metadata.isobmff.TestBoxes.box
import com.prateekmahendrakar.metadatawiper.metadata.isobmff.TestBoxes.concat
import com.prateekmahendrakar.metadatawiper.metadata.isobmff.TestBoxes.u16
import com.prateekmahendrakar.metadatawiper.metadata.isobmff.TestBoxes.u32
import com.prateekmahendrakar.metadatawiper.metadata.jpeg.JpegHandler
import com.prateekmahendrakar.metadatawiper.metadata.jpeg.JpegTestData.applicationSegment
import com.prateekmahendrakar.metadatawiper.metadata.jpeg.JpegTestData.segment
import com.prateekmahendrakar.metadatawiper.metadata.jpeg.JpegTestData.withSegments
import com.prateekmahendrakar.metadatawiper.metadata.nal.SeiTestData.decoderConfiguration
import com.prateekmahendrakar.metadatawiper.metadata.nal.SeiTestData.lengthPrefixed
import com.prateekmahendrakar.metadatawiper.metadata.nal.SeiTestData.sei
import com.prateekmahendrakar.metadatawiper.metadata.nal.SeiTestData.slice
import com.prateekmahendrakar.metadatawiper.metadata.nal.SeiTestData.userData
import com.prateekmahendrakar.metadatawiper.metadata.nal.SeiTestData.vendorUuid
import com.prateekmahendrakar.metadatawiper.metadata.nal.VideoCodec
import com.prateekmahendrakar.metadatawiper.metadata.png.PngHandler
import com.prateekmahendrakar.metadatawiper.metadata.riff.RiffBuilder.chunk
import com.prateekmahendrakar.metadatawiper.metadata.riff.RiffBuilder.riff
import com.prateekmahendrakar.metadatawiper.metadata.webp.WebPHandler
import org.junit.Test
import java.nio.ByteBuffer
import java.nio.ByteOrder
import java.util.zip.CRC32

// A marker in every place a picture can hold metadata, padding or leftovers, including what Google's AI tools write.
class ImageMarkerTest {

    // region State

    private val marker = MarkerHarness.bytes

    private val aiCredit = ("<x:xmpmeta xmlns:x=\"adobe:ns:meta/\"><photoshop:Credit>Made with Google AI ${MarkerHarness.TEXT}</photoshop:Credit>" +
                            "<Iptc4xmpExt:DigitalSourceType>trainedAlgorithmicMedia</Iptc4xmpExt:DigitalSourceType></x:xmpmeta>").toByteArray()

    // The start of a C2PA manifest store: a JUMBF superbox with its description box.
    private val contentCredentials = box("jumb", box("jumd", "c2pa".toByteArray(), ByteArray(12), "\u0003c2pa\u0000".toByteArray()), box("cbor", marker))

    private val hevcConfiguration = decoderConfiguration(VideoCodec.Hevc, 4)

    // endregion State

    // region JPEG, PNG, WebP

    @Test
    fun cleansJpeg() {
        val harness = MarkerHarness(JpegHandler())
        val base = harness.fixture("jpeg-clean.jpg")
        val cmyk = harness.fixture("jpeg-cmyk.jpg")
        val adobe = cmyk.indexOfText("Adobe") - 4
        harness.assertRemoved(mapOf("AI credit in XMP" to withSegments(base, applicationSegment(0xE1, "http://ns.adobe.com/xap/1.0/\u0000", aiCredit)),
                                    "AI credit in IPTC" to withSegments(base, applicationSegment(0xED, "Photoshop 3.0\u0000", marker)),
                                    "content credentials" to withSegments(base, applicationSegment(0xEB, "JP\u0000\u0001\u0000\u0000\u0000\u0001", contentCredentials)),
                                    "comment" to withSegments(base, segment(0xFE, marker)),
                                    "damaged EXIF" to withSegments(base, applicationSegment(0xE1, "Exif\u0000\u0000", marker)),
                                    "after the image" to base + marker,
                                    "end of the Adobe segment" to cmyk.copyOf(adobe) + applicationSegment(0xEE, "Adobe", ByteArray(7) + marker) +
                                                                  cmyk.copyOfRange(adobe + 16, cmyk.size),
                                    "short Adobe segment" to withSegments(base, applicationSegment(0xEE, "Adobe", marker.copyOf(6)), segment(0xFE, marker))))
    }

    @Test
    fun cleansPng() {
        val harness = MarkerHarness(PngHandler())
        val base = harness.fixture("png-clean.png")
        val places = mapOf("AI credit in XMP" to pngChunk("iTXt", "XML:com.adobe.xmp\u0000\u0000\u0000\u0000\u0000".toByteArray() + aiCredit),
                           "text" to pngChunk("tEXt", "Software\u0000".toByteArray() + marker),
                           "content credentials" to pngChunk("caBX", contentCredentials),
                           "palette name" to pngChunk("sPLT", marker + 0 + 8),
                           "oversized pixel density" to pngChunk("pHYs", ByteArray(9) { 1 } + marker),
                           "oversized gamma" to pngChunk("gAMA", u32(45455) + marker))
        harness.assertRemoved(places.mapValues { insertAfterHeader(base, it.value) } +
                              mapOf("after the image" to base + marker,
                                    "end chunk" to base.copyOf(base.size - 12) + pngChunk("IEND", marker)))
    }

    @Test
    fun cleansWebP() {
        val harness = MarkerHarness(WebPHandler())
        val image = harness.fixture("webp-simple.webp").let { it.copyOfRange(12, it.size) }
        val extended = chunk("VP8X", ByteArray(4) + byteArrayOf(63, 0, 0, 63, 0, 0))
        val frame = chunk("ANMF", ByteArray(16) + chunk("ABCD", marker) + image)
        harness.assertRemoved(mapOf("AI credit in XMP" to riff("WEBP", extended, image, chunk("XMP ", aiCredit)),
                                    "content credentials" to riff("WEBP", extended, image, chunk("C2PA", contentCredentials)),
                                    "unknown chunk" to riff("WEBP", extended, image, chunk("ABCD", marker)),
                                    "after the image" to riff("WEBP", image) + marker,
                                    "end of the extended header" to riff("WEBP", chunk("VP8X", ByteArray(10) + marker), image),
                                    "end of the animation header" to riff("WEBP", extended, chunk("ANIM", ByteArray(6) + marker), image),
                                    "inside an animation frame" to riff("WEBP", extended, chunk("ANIM", ByteArray(6)), frame)))
    }

    // endregion JPEG, PNG, WebP

    // region GIF and BMP

    @Test
    fun cleansGif() {
        val harness = MarkerHarness(GifHandler())
        val base = harness.fixture("gif-metadata.gif")
        val headerEnd = 13 + 3 * (1 shl ((base[10].toInt() and 7) + 1))
        val block = byteArrayOf(marker.size.toByte()) + marker + 0
        val looping = byteArrayOf(0x21, 0xFF.toByte(), 11) + "NETSCAPE2.0".toByteArray()
        val places = mapOf("comment" to byteArrayOf(0x21, 0xFE.toByte()) + block,
                           "application block" to byteArrayOf(0x21, 0xFF.toByte(), 11) + "VENDORID1.0".toByteArray() + block,
                           "looping block" to looping + byteArrayOf(3, 1, 0, 0) + block,
                           "looping block alone" to looping + block)
        harness.assertRemoved(places.mapValues { base.copyOf(headerEnd) + it.value + base.copyOfRange(headerEnd, base.size) } +
                              ("after the image" to base + marker))
    }

    @Test
    fun cleansBmp() {
        val harness = MarkerHarness(BmpHandler())
        val base = harness.fixture("bmp-plain.bmp")
        val pixelOffset = ByteBuffer.wrap(base).order(ByteOrder.LITTLE_ENDIAN).getInt(10)
        val beforePixels = base.copyOf(pixelOffset) + marker + base.copyOfRange(pixelOffset, base.size)
        ByteBuffer.wrap(beforePixels).order(ByteOrder.LITTLE_ENDIAN).putInt(10, pixelOffset + marker.size)

        val linked = harness.fixture("bmp-linked-profile.bmp")
        val profileOffset = 14 + ByteBuffer.wrap(linked).order(ByteOrder.LITTLE_ENDIAN).getInt(126)
        val beforeProfile = linked.copyOf(profileOffset) + marker + linked.copyOfRange(profileOffset, linked.size)
        ByteBuffer.wrap(beforeProfile).order(ByteOrder.LITTLE_ENDIAN).putInt(126, profileOffset - 14 + marker.size)
        harness.assertRemoved(mapOf("after the image" to base + marker,
                                    "between the headers and the pixels" to beforePixels,
                                    "between the pixels and the profile" to beforeProfile))
    }

    // endregion GIF and BMP

    // region HEIF

    @Test
    fun cleansHeif() {
        val harness = MarkerHarness(HeifHandler(FileFormat.Heif))
        val picture = HeifTestItem(1, "hvc1", hevcSlice())
        val configuration = box("hvcC", hevcConfiguration)
        fun file(items: List<HeifTestItem> = listOf(picture),
                 change: HeifBuilder.() -> Unit = {}): ByteArray {
            return HeifBuilder(items).apply {
                properties = listOf(configuration)
                associations = listOf(Triple(1, 1, true))
                change()
            }.build()
        }

        val pictureWithNote = lengthPrefixed(4, sei(VideoCodec.Hevc, userData(vendorUuid, marker)), slice(VideoCodec.Hevc, 0x41))
        harness.assertRemoved(mapOf("AI credit in XMP" to file(listOf(picture, HeifTestItem(2, "mime", aiCredit, contentType = "application/rdf+xml"))),
                                    "content credentials" to file { trailingBoxes = listOf(box("uuid", ByteArray(16) { 7 }, contentCredentials)) },
                                    "item name" to file(listOf(HeifTestItem(1, "hvc1", hevcSlice(), name = MarkerHarness.TEXT))),
                                    "handler name" to file { handlerName = MarkerHarness.TEXT },
                                    "padding box" to file { trailingBoxes = listOf(box("free", marker)) },
                                    "padding box in the item list" to file { extraMetaBoxes = listOf(box("free", marker)) },
                                    "padding property" to file { properties = listOf(configuration, box("free", marker)) },
                                    "data no item uses" to file { unreferencedMedia = marker },
                                    "picture stream" to file(listOf(HeifTestItem(1, "hvc1", pictureWithNote))),
                                    "picture stream in pieces" to file(listOf(HeifTestItem(1, "hvc1", pictureWithNote, extents = 3))),
                                    "decoder configuration" to file { properties = listOf(box("hvcC", hevcConfigurationWithNote())) }))
    }

    @Test
    fun saysWhichHeifPictureWasntChecked() {
        val harness = MarkerHarness(HeifHandler(FileFormat.Heif))
        val jpeg = withSegments(harness.fixture("jpeg-clean.jpg"), segment(0xFE, marker))
        harness.assertWarned(mapOf("JPEG with a comment" to HeifBuilder(listOf(HeifTestItem(1, "jpeg", jpeg))).build(),
                                   "damaged JPEG" to HeifBuilder(listOf(HeifTestItem(1, "jpeg", marker))).build()),
                             MetadataWarning(MetadataWarningKind.PictureDataNotChecked, listOf("jpeg")))
        val damaged = HeifBuilder(listOf(HeifTestItem(1, "hvc1", marker))).apply {
            properties = listOf(box("hvcC", hevcConfiguration))
            associations = listOf(Triple(1, 1, true))
        }.build()
        val noConfiguration = HeifBuilder(listOf(HeifTestItem(1, "hvc1", marker))).apply {
            properties = listOf(box("hvcC", ByteArray(2)))
            associations = listOf(Triple(1, 1, true))
        }.build()
        harness.assertWarned(mapOf("damaged HEVC" to damaged, "configuration cut short" to noConfiguration),
                             MetadataWarning(MetadataWarningKind.PictureDataNotChecked, listOf("hvc1")))

        // The marker reads as a parameter set that's longer than the record.
        val damagedConfiguration = HeifBuilder(listOf(HeifTestItem(1, "hvc1", hevcSlice()))).apply {
            properties = listOf(box("hvcC", hevcConfiguration.copyOf(22) + 1 + marker))
        }.build()
        harness.assertWarned(mapOf("damaged configuration" to damagedConfiguration), MetadataWarning(MetadataWarningKind.PictureDataNotChecked, listOf("hvcC")))
    }

    private fun hevcSlice(): ByteArray = lengthPrefixed(4, slice(VideoCodec.Hevc, 0x41))

    @Test
    fun keepsImageDataItCantPlace() {
        val harness = MarkerHarness(HeifHandler(FileFormat.Heif))
        val elsewhere = HeifTestItem(2, "hvc1", hevcSlice(), dataReferenceIndex = 1)
        val input = HeifBuilder(listOf(HeifTestItem(1, "hvc1", hevcSlice()), elsewhere)).apply { unreferencedMedia = marker }.build()
        harness.assertWarned(mapOf("image in another file" to input),
                             MetadataWarning(MetadataWarningKind.UnreferencedDataKept, listOf((marker.size + hevcSlice().size).toString())))
    }

    // One array of one prefix SEI unit, which is where ffmpeg puts x265's settings.
    private fun hevcConfigurationWithNote(): ByteArray {
        val unit = sei(VideoCodec.Hevc, userData(vendorUuid, marker))
        return hevcConfiguration.copyOf(22) + concat(byteArrayOf(1, 39), u16(1), u16(unit.size), unit)
    }

    // endregion HEIF

    // region Bytes

    private fun pngChunk(type: String,
                         data: ByteArray): ByteArray {
        val body = type.toByteArray() + data
        return u32(data.size.toLong()) + body + u32(CRC32().apply { update(body) }.value)
    }

    private fun insertAfterHeader(png: ByteArray,
                                  chunk: ByteArray): ByteArray {
        val headerEnd = 8 + 25
        return png.copyOf(headerEnd) + chunk + png.copyOfRange(headerEnd, png.size)
    }

    private fun ByteArray.indexOfText(text: String): Int = String(this, Charsets.ISO_8859_1).indexOf(text)

    // endregion Bytes
}
