package app.milaffat

import android.os.Bundle
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.activity.viewModels
import androidx.appcompat.app.AppCompatActivity
import androidx.compose.animation.AnimatedContent
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.togetherWith
import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.core.splashscreen.SplashScreen.Companion.installSplashScreen
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.activity.compose.BackHandler
import app.milaffat.data.Settings
import app.milaffat.data.ThemeMode
import app.milaffat.ui.files.FilesScreen
import app.milaffat.ui.files.FilesViewModel
import app.milaffat.ui.permission.PermissionScreen
import app.milaffat.ui.permission.hasStorageAccess
import app.milaffat.ui.settings.AboutScreen
import app.milaffat.ui.settings.SettingsScreen
import app.milaffat.ui.splash.SplashScreen
import app.milaffat.ui.theme.MilaffatTheme
import app.milaffat.update.UpdateCenter
import app.milaffat.ui.viewer.ImageViewerScreen
import app.milaffat.ui.viewer.PdfViewerScreen
import app.milaffat.ui.viewer.TextEditorScreen
import app.milaffat.ui.viewer.ViewerKind
import app.milaffat.ui.viewer.DocxViewerScreen
import app.milaffat.ui.wifi.WifiShareScreen
import app.milaffat.ui.player.VideoPlayerScreen

enum class Screen { FILES, SETTINGS, ABOUT, IMAGE, PDF, TEXT, WIFI, VIDEO, DOCX }

class MainActivity : AppCompatActivity() {

    private val filesVm: FilesViewModel by viewModels()

    override fun onCreate(savedInstanceState: Bundle?) {
        installSplashScreen()
        super.onCreate(savedInstanceState)
        enableEdgeToEdge()
        setContent {
            val settings by Settings.state.collectAsStateWithLifecycle()
            val dark = when (settings.themeMode) {
                ThemeMode.AUTO -> isSystemInDarkTheme()
                ThemeMode.DARK -> true
                ThemeMode.LIGHT -> false
            }
            MilaffatTheme(dark = dark) {
                var showSplash by rememberSaveable { mutableStateOf(savedInstanceState == null) }
                var granted by rememberSaveable { mutableStateOf(hasStorageAccess(this)) }
                var screen by rememberSaveable { mutableStateOf(Screen.FILES) }
                var viewerPath by rememberSaveable { mutableStateOf("") }

                LaunchedEffect(granted) { if (granted) filesVm.start() }
                LaunchedEffect(Unit) { if (!BuildConfig.DEBUG) UpdateCenter.autoCheck(this) }

                when {
                    showSplash -> SplashScreen { showSplash = false }
                    !granted -> PermissionScreen { granted = true }
                    else -> {
                        BackHandler(enabled = screen != Screen.FILES && screen != Screen.TEXT) {
                            screen = if (screen == Screen.ABOUT) Screen.SETTINGS else Screen.FILES
                        }
                        AnimatedContent(
                            targetState = screen,
                            transitionSpec = { fadeIn() togetherWith fadeOut() },
                            label = "screen",
                        ) { s ->
                            when (s) {
                                Screen.FILES -> FilesScreen(
                                    filesVm,
                                    onOpenSettings = { screen = Screen.SETTINGS },
                                    onOpenAbout = { screen = Screen.ABOUT },
                                    onOpenWifi = { screen = Screen.WIFI },
                                    onOpenViewer = { kind, path ->
                                        viewerPath = path
                                        screen = when (kind) {
                                            ViewerKind.IMAGE -> Screen.IMAGE
                                            ViewerKind.PDF -> Screen.PDF
                                            ViewerKind.TEXT -> Screen.TEXT
                                            ViewerKind.VIDEO -> Screen.VIDEO
                                            ViewerKind.DOCX -> Screen.DOCX
                                        }
                                    },
                                )
                                Screen.SETTINGS -> SettingsScreen(
                                    onBack = { screen = Screen.FILES },
                                    onAbout = { screen = Screen.ABOUT },
                                )
                                Screen.ABOUT -> AboutScreen(onBack = { screen = Screen.SETTINGS })
                                Screen.IMAGE -> ImageViewerScreen(viewerPath) { screen = Screen.FILES }
                                Screen.PDF -> PdfViewerScreen(viewerPath) { screen = Screen.FILES }
                                Screen.TEXT -> TextEditorScreen(viewerPath) { screen = Screen.FILES }
                                Screen.WIFI -> WifiShareScreen { screen = Screen.FILES }
                                Screen.VIDEO -> VideoPlayerScreen(viewerPath) { screen = Screen.FILES }
                                Screen.DOCX -> DocxViewerScreen(viewerPath) { screen = Screen.FILES }
                            }
                        }
                    }
                }
            }
        }
    }

    override fun onResume() {
        super.onResume()
        // Uppdatera listorna när man kommer tillbaka till appen (filer kan ha ändrats)
        if (hasStorageAccess(this)) filesVm.reloadAll()
    }
}
