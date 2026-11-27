package com.prateekmahendrakar.metadatawiper.utils

import android.content.Context
import android.content.pm.PackageManager
import android.os.Build

// The same APK ships on Play, F-Droid and GitHub, so the store is read at run time, not built in.
object InstallSource {

    // region State

    private const val GOOGLE_PLAY = "com.android.vending"

    // endregion State

    // region Methods

    fun isGooglePlay(context: Context): Boolean = installerOf(context) == GOOGLE_PLAY

    private fun installerOf(context: Context): String? {
        val packageManager = context.packageManager
        return try {
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.R) {
                packageManager.getInstallSourceInfo(context.packageName).installingPackageName
            } else {
                @Suppress("DEPRECATION")
                packageManager.getInstallerPackageName(context.packageName)
            }
        } catch (_: PackageManager.NameNotFoundException) {
            null
        } catch (_: IllegalArgumentException) {
            null
        }
    }

    // endregion Methods
}
