package com.prateekmahendrakar.metadatawiper.metadata.nal

// How a video track's frames are coded: the codec, and how many bytes give each NAL unit's length. Null means start codes (Annex B) instead.
data class FrameFormat(val codec: VideoCodec,
                       val lengthSize: Int?)
