package com.prateekmahendrakar.metadatawiper.metadata.wav

import com.prateekmahendrakar.metadatawiper.metadata.io.FileSpan
import com.prateekmahendrakar.metadatawiper.metadata.riff.RiffChunk

/*
 * The top-level chunks of a WAV, RF64 or BW64 file. [end] is where the RIFF ends; anything
 * after it isn't part of the file. [strayBytes] are fewer than a chunk header's worth at the end
 * of the RIFF. [riffSizeField] is where the RIFF size lives (the header, or `ds64` in RF64) and
 * how wide it is; it's null when the size is a placeholder a recorder never filled in, which is
 * left as it is.
 */
class WavLayout(val chunks: List<RiffChunk>,
                val end: Long,
                val strayBytes: FileSpan?,
                val riffSizeField: FileSpan?)
