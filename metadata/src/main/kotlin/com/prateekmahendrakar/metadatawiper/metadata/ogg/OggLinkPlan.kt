package com.prateekmahendrakar.metadatawiper.metadata.ogg

import com.prateekmahendrakar.metadatawiper.metadata.io.FileSpan

/*
 * How a strip rewrites one link: [headerPages] replace the pages in [headerSpan], and every
 * later page up to [end] moves its sequence number by [sequenceShift], with a new CRC.
 */
class OggLinkPlan(val headerSpan: FileSpan,
                  val headerPages: ByteArray,
                  val end: Long,
                  val sequenceShift: Int)
