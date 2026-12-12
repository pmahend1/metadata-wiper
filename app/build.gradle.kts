import kotlinx.kover.gradle.plugin.dsl.CoverageUnit
import kotlinx.kover.gradle.plugin.dsl.GroupingEntityType

plugins {
    alias(libs.plugins.android.application)
    alias(libs.plugins.kotlin.compose)
    alias(libs.plugins.kotlinx.kover)
}

android {
    namespace = "com.prateekmahendrakar.metadatawiper"
    compileSdk = 37

    defaultConfig {
        applicationId = "com.prateekmahendrakar.metadatawiper"
        minSdk = 26
        targetSdk = 37
        versionCode = 220
        versionName = "2.2.0"

        testInstrumentationRunner = "androidx.test.runner.AndroidJUnitRunner"
    }

    signingConfigs {
        create("release") {
            val keystorePath = System.getenv("KEYSTORE_PATH")
            if (keystorePath != null) {
                storeFile = file(keystorePath)
                storePassword = System.getenv("KEYSTORE_PASSWORD")
                keyAlias = System.getenv("KEY_ALIAS")
                keyPassword = System.getenv("KEY_PASSWORD")
            }
        }
    }

    buildTypes {
        release {
            // Without a keystore (F-Droid, contributors) this builds an unsigned release APK.
            if (System.getenv("KEYSTORE_PATH") != null) {
                signingConfig = signingConfigs.getByName("release")
            }
            isMinifyEnabled = true
            isShrinkResources = true
            proguardFiles(getDefaultProguardFile("proguard-android-optimize.txt"), "proguard-rules.pro")
            ndk {
                debugSymbolLevel = "SYMBOL_TABLE"
            }
        }
    }

    // Google's encrypted dependency block is flagged by F-Droid; Play still gets it in the bundle.
    dependenciesInfo {
        includeInApk = false
        includeInBundle = true
    }

    buildFeatures {
        compose = true
    }
    compileSdkMinor = 1

    // Robolectric reads the merged resources, so tests see the real strings in each locale.
    testOptions {
        unitTests {
            isIncludeAndroidResources = true
        }
    }
}

kotlin {
    jvmToolchain(25)
}

dependencies {
    implementation(project(":metadata"))
    kover(project(":metadata"))
    implementation(libs.androidx.core.ktx)
    implementation(libs.androidx.lifecycle.runtime.ktx)
    implementation(libs.androidx.activity.compose)
    implementation(platform(libs.androidx.compose.bom))
    implementation(libs.androidx.ui)
    implementation(libs.androidx.ui.graphics)
    implementation(libs.androidx.ui.tooling.preview)
    implementation(libs.androidx.material3)
    implementation(libs.androidx.exifinterface)
    implementation(libs.coil.compose)
    implementation(libs.coil.video)
    implementation(libs.androidx.core.splash)

    testImplementation(libs.junit)
    testImplementation(libs.robolectric)

    androidTestImplementation(libs.androidx.junit)
    androidTestImplementation(libs.androidx.espresso.core)
    androidTestImplementation(platform(libs.androidx.compose.bom))
    androidTestImplementation(libs.androidx.ui.test.junit4)

    debugImplementation(libs.androidx.ui.tooling)
    debugImplementation(libs.androidx.ui.test.manifest)
}

// "unit" is debug plus :metadata's matching variant, so one report covers both modules.
kover {
    currentProject {
        createVariant("unit") {
            add("debug")
        }
    }
    reports {
        // Composables and the activity are checked on a device; logic in ui/ (StructuralLabel, …) still counts.
        filters {
            excludes {
                annotatedBy("androidx.compose.runtime.Composable")
                classes("*.ComposableSingletons*",
                        "com.prateekmahendrakar.metadatawiper.MainActivity*")
                packages("com.prateekmahendrakar.metadatawiper.ui.theme")
                // MediaExtractor, MediaCodec and pdfium don't run under Robolectric; the instrumented tests cover these.
                classes("com.prateekmahendrakar.metadatawiper.verify.MediaDecodeVerifier*",
                        "com.prateekmahendrakar.metadatawiper.verify.PdfVerifier*",
                        "com.prateekmahendrakar.metadatawiper.pdf.PdfPages*",
                        "com.prateekmahendrakar.metadatawiper.ui.PdfPageDecoder*")
            }
        }
        variant("unit") {
            log {
                header = "Line coverage by package"
                groupBy = GroupingEntityType.PACKAGE
                format = "<entity>: <value>%"
            }
        }
        // :app's classes alone, so each module has to reach the minimum on its own. CI runs koverVerifyDebug.
        variant("debug") {
            verify {
                rule {
                    minBound(99)
                    minBound(93, CoverageUnit.BRANCH)
                }
            }
        }
    }
}
