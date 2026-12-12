import kotlinx.kover.gradle.plugin.dsl.CoverageUnit

plugins {
    alias(libs.plugins.jetbrains.kotlin.jvm)
    alias(libs.plugins.kotlinx.kover)
}

kotlin {
    jvmToolchain(25)
}

dependencies {
    testImplementation(libs.junit)

    // An independent PDF parser to check our reader and writer against. Tests only, never shipped.
    testImplementation(libs.apache.pdfbox)
}

// The app's "unit" coverage variant merges this one, so one report covers both modules.
kover {
    currentProject {
        createVariant("unit") {
            add("jvm")
        }
    }
    // The same minimum as :app's, checked on this module's classes alone. CI runs koverVerify.
    reports {
        verify {
            rule {
                minBound(99)
                minBound(93, CoverageUnit.BRANCH)
            }
        }
    }
}
