package com.prateekmahendrakar.metadatawiper

import android.content.Intent
import android.graphics.Color
import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.SystemBarStyle
import androidx.activity.compose.BackHandler
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.activity.viewModels
import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalView
import androidx.compose.ui.res.stringResource
import androidx.core.splashscreen.SplashScreen.Companion.installSplashScreen
import coil.Coil
import coil.ImageLoader
import coil.decode.VideoFrameDecoder
import com.prateekmahendrakar.metadatawiper.model.Theme
import com.prateekmahendrakar.metadatawiper.share.ShareIntents
import com.prateekmahendrakar.metadatawiper.ui.HomeScreen
import com.prateekmahendrakar.metadatawiper.ui.RecoverySection
import com.prateekmahendrakar.metadatawiper.ui.ResultsScreen
import com.prateekmahendrakar.metadatawiper.ui.ReviewScreen
import com.prateekmahendrakar.metadatawiper.ui.SettingsScreen
import com.prateekmahendrakar.metadatawiper.ui.theme.MetaDataWiperTheme
import com.prateekmahendrakar.metadatawiper.viewmodel.SettingsViewModel
import com.prateekmahendrakar.metadatawiper.wipe.WipeViewModel

class MainActivity : ComponentActivity() {
    private val settingsViewModel: SettingsViewModel by viewModels()
    private val wipeViewModel: WipeViewModel by viewModels { WipeViewModel.Factory }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        installSplashScreen()
        Coil.setImageLoader(ImageLoader.Builder(this).components { add(VideoFrameDecoder.Factory()) }.build())

        // A recreated activity (rotation, process restore) gets the same intent back; it was already handled.
        if (savedInstanceState == null) {
            selectSharedFiles(intent)
        }

        enableEdgeToEdge()
        setContent {
            val theme by settingsViewModel.theme.collectAsState()
            val overwriteOriginal by settingsViewModel.overwriteOriginal.collectAsState()
            val privacy by settingsViewModel.privacy.collectAsState()
            val wipeState by wipeViewModel.uiState.collectAsState()
            val recoveryState by wipeViewModel.recoveryState.collectAsState()
            val useDarkTheme = when (theme) {
                Theme.System -> isSystemInDarkTheme()
                Theme.Light -> false
                Theme.Dark -> true
            }

            // Bar icons follow the app's theme, which can differ from the system's.
            DisposableEffect(useDarkTheme) {
                val barStyle = if (useDarkTheme) {
                    SystemBarStyle.dark(Color.TRANSPARENT)
                } else {
                    SystemBarStyle.light(Color.TRANSPARENT, Color.TRANSPARENT)
                }
                enableEdgeToEdge(statusBarStyle = barStyle, navigationBarStyle = barStyle)
                onDispose { }
            }

            // A long wipe has no foreground service, so a sleeping screen could end it.
            val view = LocalView.current
            val isWiping = wipeState.progress != null
            val keepsScreenOn = isWiping || wipeState.loading != null || recoveryState.progress != null
            DisposableEffect(view, keepsScreenOn) {
                view.keepScreenOn = keepsScreenOn
                onDispose { view.keepScreenOn = false }
            }

            MetaDataWiperTheme(darkTheme = useDarkTheme) {
                var showSettings by rememberSaveable { mutableStateOf(false) }
                val versionName = remember { packageManager.getPackageInfo(packageName, 0).versionName ?: "" }

                val context = LocalContext.current
                val pendingShare = wipeState.pendingShare
                val shareTitle = stringResource(id = R.string.share_chooser_title)
                LaunchedEffect(pendingShare) {
                    if (pendingShare != null) {
                        context.startActivity(ShareIntents.chooserFor(pendingShare, shareTitle))
                        wipeViewModel.onShareLaunched()
                    }
                }

                val recovery: (@Composable () -> Unit)? = if (recoveryState.hasContent) {
                    {
                        RecoverySection(state = recoveryState,
                                        isBusy = wipeState.isBusy,
                                        onSaveKeptCopy = { entry, uri -> wipeViewModel.saveKeptCopy(entry, uri) },
                                        onDiscardKeptCopy = { wipeViewModel.discardKeptCopy(it) },
                                        onDismissNotice = { wipeViewModel.dismissNotice(it) })
                    }
                } else {
                    null
                }

                when {
                    showSettings -> {
                        BackHandler { showSettings = false }
                        SettingsScreen(theme = theme,
                                       onThemeChange = { settingsViewModel.setTheme(it) },
                                       overwriteOriginal = overwriteOriginal,
                                       onOverwriteOriginalChange = { settingsViewModel.setOverwriteOriginal(it) },
                                       privacy = privacy,
                                       onKeepColorProfileChange = { settingsViewModel.setKeepColorProfile(it) },
                                       onKeepOrientationChange = { settingsViewModel.setKeepOrientation(it) },
                                       onKeepMediaInfoChange = { settingsViewModel.setKeepMediaInfo(it) },
                                       onRandomizeFileNamesChange = { settingsViewModel.setRandomizeFileNames(it) },
                                       appVersion = versionName,
                                       onBack = { showSettings = false })
                    }

                    wipeState.results.isNotEmpty() || isWiping -> {
                        BackHandler { wipeViewModel.clear() }
                        ResultsScreen(state = wipeState,
                                      onCancel = { wipeViewModel.cancel() },
                                      onShare = { wipeViewModel.shareCleaned(privacy) },
                                      onDone = { wipeViewModel.clear() },
                                      recovery = recovery)
                    }

                    wipeState.files.isNotEmpty() -> {
                        BackHandler { wipeViewModel.clear() }
                        ReviewScreen(state = wipeState,
                                     settings = privacy,
                                     overwriteOriginal = overwriteOriginal,
                                     onBack = { wipeViewModel.clear() },
                                     onOverwrite = { wipeViewModel.overwriteOriginals(privacy) },
                                     onSaveTo = { wipeViewModel.saveTo(it, privacy) },
                                     onSaveToFolder = { wipeViewModel.saveToFolder(it, privacy) },
                                     onShare = { wipeViewModel.share(privacy) },
                                     onAddFiles = { wipeViewModel.add(it) },
                                     onRemoveFile = { wipeViewModel.remove(it) },
                                     onCancelLoading = { wipeViewModel.cancel() })
                    }

                    else -> HomeScreen(isBusy = wipeState.isBusy,
                                       loading = wipeState.loading,
                                       isCancelling = wipeState.isCancelling,
                                       onCancelLoading = { wipeViewModel.cancel() },
                                       onFilesSelected = { wipeViewModel.select(it) },
                                       onOpenSettings = { showSettings = true },
                                       recovery = recovery)
                }
            }
        }
    }

    override fun onNewIntent(intent: Intent) {
        super.onNewIntent(intent)
        selectSharedFiles(intent)
    }

    private fun selectSharedFiles(intent: Intent) {
        val uris = ShareIntents.urisFrom(intent)
        if (uris.isNotEmpty()) {
            wipeViewModel.selectShared(uris)
        }
    }
}
