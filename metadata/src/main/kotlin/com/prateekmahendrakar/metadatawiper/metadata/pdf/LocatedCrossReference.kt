package com.prateekmahendrakar.metadatawiper.metadata.pdf

// A cross-reference chain and the offset its newest section was read from.
data class LocatedCrossReference(val crossReference: PdfCrossReference,
                                 val offset: Long)
