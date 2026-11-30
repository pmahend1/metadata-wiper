package com.prateekmahendrakar.metadatawiper.metadata.pdf

// An open element while XmpSummaryReader walks the packet.
class XmpElement(val namespace: String,
                 val localName: String,
                 val prefixes: Map<String, String>,
                 val role: XmpElementRole,
                 val property: XmpProperty?,
                 val parent: XmpElement?) {

    // region State

    val text = StringBuilder()

    // endregion State
}
