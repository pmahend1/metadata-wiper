plugins {
    alias(libs.plugins.jetbrains.kotlin.jvm)
}

kotlin {
    jvmToolchain(25)
}

dependencies {
    testImplementation(libs.junit)

    // An independent PDF parser to check our reader and writer against. Tests only, never shipped.
    testImplementation(libs.apache.pdfbox)
}
