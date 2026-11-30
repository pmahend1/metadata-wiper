package com.prateekmahendrakar.metadatawiper.metadata.pdf

// One top-level XMP property: every text value found inside it, and how many items its array holds.
class XmpProperty(val namespace: String,
                  val name: String) {

    // region State

    val values = mutableListOf<String>()

    var itemCount = 0

    // endregion State
}
