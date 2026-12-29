package com.prateekmahendrakar.metadatawiper.metadata.matroska

import com.prateekmahendrakar.metadatawiper.metadata.ebml.EbmlId

/*
 * The children the Matroska specification gives the kept masters that hold structure rather than
 * media or metadata: the file header, the index, block groups and chapters. Anything else inside
 * one is padding or data this app doesn't know.
 */
object MatroskaStructure {

    // region State

    private const val DOC_TYPE_EXTENSION = 0x4281L
    private const val CUE_POINT = 0xBBL
    private const val CUE_TRACK_POSITIONS = 0xB7L
    private const val CUE_REFERENCE = 0xDBL
    private const val EDITION_DISPLAY = 0x4520L
    private const val CHAPTER_TRACK = 0x8FL
    private const val CHAPTER_PROCESS = 0x6944L
    private const val CHAPTER_PROCESS_COMMAND = 0x6911L

    private val children = mapOf(EbmlId.EBML to setOf(0x4286L, 0x42F7L, 0x42F2L, 0x42F3L, 0x4282L, 0x4287L, 0x4285L, DOC_TYPE_EXTENSION),
                                 DOC_TYPE_EXTENSION to setOf(0x4283L, 0x4284L),
                                 EbmlId.CUES to setOf(CUE_POINT),
                                 CUE_POINT to setOf(0xB3L, CUE_TRACK_POSITIONS),
                                 CUE_TRACK_POSITIONS to setOf(0xF7L, 0xF1L, 0xF0L, 0xB2L, 0x5378L, 0xEAL, CUE_REFERENCE),
                                 CUE_REFERENCE to setOf(0x96L, 0x97L, 0x535FL, 0xEBL),
                                 EbmlId.BLOCK_GROUP to setOf(EbmlId.BLOCK, 0xA2L, 0x75A1L, 0x9BL, 0xFAL, 0xFBL, 0xFDL, 0xA4L, 0x75A2L, 0x8EL,
                                                             0xC8L, EbmlId.ENCRYPTED_BLOCK),
                                 EbmlId.CHAPTERS to setOf(EbmlId.EDITION_ENTRY),
                                 EbmlId.EDITION_ENTRY to setOf(0x45BCL, 0x45BDL, 0x45DBL, 0x45DDL, EDITION_DISPLAY, EbmlId.CHAPTER_ATOM),
                                 EDITION_DISPLAY to setOf(0x4521L, 0x45E4L),
                                 EbmlId.CHAPTER_ATOM to setOf(EbmlId.CHAPTER_ATOM, 0x73C4L, 0x5654L, 0x91L, 0x92L, 0x98L, 0x4598L, 0x4588L, 0x6E67L,
                                                              0x6EBCL, 0x63C3L, CHAPTER_TRACK, EbmlId.CHAPTER_DISPLAY, CHAPTER_PROCESS),
                                 CHAPTER_TRACK to setOf(0x89L),
                                 EbmlId.CHAPTER_DISPLAY to setOf(EbmlId.CHAP_STRING, 0x437CL, 0x437DL, 0x437EL),
                                 CHAPTER_PROCESS to setOf(0x6955L, 0x450DL, CHAPTER_PROCESS_COMMAND),
                                 CHAPTER_PROCESS_COMMAND to setOf(0x6922L, 0x6933L))

    // endregion State

    // region Methods

    fun isMaster(id: Long): Boolean = id in children

    fun allows(parent: Long,
               child: Long): Boolean = child == EbmlId.CRC32 || child in children.getValue(parent)

    // endregion Methods
}
