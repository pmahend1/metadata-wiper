package com.prateekmahendrakar.metadatawiper.verify

// length is shorter than bytes.size for the last block, or when the channel ends before its stated size.
class CachedBlock(val bytes: ByteArray,
                  val length: Int)
