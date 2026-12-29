package com.prateekmahendrakar.metadatawiper.metadata.nal

import com.prateekmahendrakar.metadatawiper.metadata.MalformedFileException
import com.prateekmahendrakar.metadatawiper.metadata.io.BinaryReader
import com.prateekmahendrakar.metadatawiper.metadata.io.FileSpan

/*
 * Finds SEI user data in the codec data stored beside a track or picture rather than in its
 * frames: ffmpeg copies x265's settings into the `hvcC` record, and parameter sets behind start
 * codes can have SEI units among them. An `avcC` record holds only parameter sets.
 */
class DecoderConfigurationScanner(private val reader: BinaryReader,
                                  private val blanker: SeiBlanker) {

    // region State

    private companion object {
        // Parameter sets are a few hundred bytes.
        const val MAX_SIZE = 1024 * 1024L

        // `hvcC` ends with a count of arrays. Each is a NAL unit type and a count of units, each unit behind its length.
        const val HEVC_ARRAY_COUNT_OFFSET = 22
        const val ARRAY_HEADER_SIZE = 3
        const val UNIT_LENGTH_SIZE = 2
    }

    // endregion State

    // region Methods

    fun scan(codec: VideoCodec,
             record: FileSpan) {
        if (record.length > MAX_SIZE) {
            throw MalformedFileException("Decoder configuration of ${record.length} bytes at offset ${record.start}")
        }
        reader.seek(record.start)
        val bytes = reader.readBytes(record.length.toInt())
        if (DecoderConfiguration.startsWithStartCode(bytes)) {
            AnnexBNalSplitter(codec) { blanker.blank(codec, it) }.apply {
                feed(bytes, 0, bytes.size, record.start)
                finish()
            }
        } else if (codec == VideoCodec.Hevc && bytes.size > HEVC_ARRAY_COUNT_OFFSET) {
            scanArrays(bytes, record.start)
        }
    }

    private fun scanArrays(bytes: ByteArray,
                           fileOffset: Long) {
        var position = HEVC_ARRAY_COUNT_OFFSET + 1
        repeat(bytes[HEVC_ARRAY_COUNT_OFFSET].toInt() and 0xFF) {
            requireInside(bytes, position + ARRAY_HEADER_SIZE)
            val unitCount = u16(bytes, position + 1)
            position += ARRAY_HEADER_SIZE
            repeat(unitCount) {
                requireInside(bytes, position + UNIT_LENGTH_SIZE)
                val start = position + UNIT_LENGTH_SIZE
                val end = start + u16(bytes, position)
                requireInside(bytes, end)
                if (end > start && VideoCodec.Hevc.isSei(bytes[start].toInt() and 0xFF)) {
                    blanker.blank(VideoCodec.Hevc, NalUnit(bytes.copyOfRange(start, end), listOf(FileSpan(fileOffset + start, fileOffset + end))))
                }
                position = end
            }
        }
    }

    private fun requireInside(bytes: ByteArray,
                              end: Int) {
        if (end > bytes.size) {
            throw MalformedFileException("Decoder configuration's parameter sets run past its end")
        }
    }

    private fun u16(bytes: ByteArray,
                    offset: Int): Int = ((bytes[offset].toInt() and 0xFF) shl 8) or (bytes[offset + 1].toInt() and 0xFF)

    // endregion Methods
}
