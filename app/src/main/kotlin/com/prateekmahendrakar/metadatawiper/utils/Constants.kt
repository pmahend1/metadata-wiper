package com.prateekmahendrakar.metadatawiper.utils

object Constants {

    // region State

    const val GOOGLE_PLAY_PACKAGE = "com.android.vending"
    const val PLAY_STORE_APP_URL = "market://details?id="
    const val PLAY_STORE_WEB_URL = "https://play.google.com/store/apps/details?id="
    const val SOURCE_CODE_URL = "https://github.com/pmahend1/metadata-wiper"
    const val PRIVACY_POLICY_URL = "https://pmahend1.github.io/metadata-wiper/privacy-policy.html"

    // What the pickers offer. Detection goes by content, so a mislabelled file still gets the right handler.
    val PICKABLE_MIME_TYPES = arrayOf("image/*", "video/*", "audio/*", "application/pdf")

    // endregion State
}
