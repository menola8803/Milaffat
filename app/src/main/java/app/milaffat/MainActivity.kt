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

enum class Screen { FILES, SETTINGS, ABOUT }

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

                LaunchedEffect(granted) { if (granted) filesVm.start() }

                when {
                    showSplash -> SplashScreen { showSplash = false }
                    !granted -> PermissionScreen { granted = true }
                    else -> {
                        BackHandler(enabled = screen != Screen.FILES) {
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
                                )
                                Screen.SETTINGS -> SettingsScreen(
                                    onBack = { screen = Screen.FILES },
                                    onAbout = { screen = Screen.ABOUT },
                                )
                                Screen.ABOUT -> AboutScreen(onBack = { screen = Screen.SETTINGS })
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
