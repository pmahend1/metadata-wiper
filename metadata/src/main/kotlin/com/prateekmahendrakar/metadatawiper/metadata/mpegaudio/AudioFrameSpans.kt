package com.prateekmahendrakar.metadatawiper.metadata.mpegaudio

import com.prateekmahendrakar.metadatawiper.metadata.io.FileSpan

/*
 * Where the frames of an MP3 or ADTS stream are. [frames] runs from the first frame to the
 * end of the last, a partial last frame included. Inside it, [tags] are ID3 tags between
 * frames (stream recorders write one per song) and [gaps] are other bytes no frame covers.
 * [trailing] is what follows the last frame, if anything does.
 */
data class AudioFrameSpans(val frames: FileSpan,
                           val tags: List<FileSpan>,
                           val gaps: List<FileSpan>,
                           val trailing: FileSpan?)
