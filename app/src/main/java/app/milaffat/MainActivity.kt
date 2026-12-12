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
import app.milaffat.ui.net.NetworkScreen
import app.milaffat.ui.tv.TvScreen
import app.milaffat.ui.tv.ScreenShareScreen
import app.milaffat.ui.tv.DirectTvScreen
import app.milaffat.ui.net.NetworkViewModel
import app.milaffat.ui.viewer.Viewers
import app.milaffat.media.AudioPlayer
import app.milaffat.media.MediaFormats
import app.milaffat.fs.Intents
import java.io.File
import kotlinx.coroutines.flow.first

enum class Screen { FILES, SETTINGS, ABOUT, IMAGE, PDF, TEXT, WIFI, VIDEO, DOCX, NETWORK, TV, SHARE, DIRECT, STORAGE, DUPLICATES, VAULT, BACKUP, MANUAL, OPEN_WITH }

class MainActivity : AppCompatActivity() {

    private val filesVm: FilesViewModel by viewModels()
    private val netVm: NetworkViewModel by viewModels()
    private val storageVm: app.milaffat.ui.storage.StorageViewModel by viewModels()
    private val vaultVm: app.milaffat.ui.vault.VaultViewModel by viewModels()

    /** Det en widget bad om att öppna. */
    private val widgetOpen = kotlinx.coroutines.flow.MutableStateFlow<String?>(null)

    override fun onNewIntent(intent: android.content.Intent) {
        super.onNewIntent(intent)
        intent.getStringExtra(app.milaffat.widget.WidgetOpen.EXTRA)?.let { widgetOpen.value = it }
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        installSplashScreen()
        super.onCreate(savedInstanceState)
        if (savedInstanceState == null) widgetOpen.value = intent?.getStringExtra(app.milaffat.widget.WidgetOpen.EXTRA)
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
                // Skärmen som visarna går tillbaka till
                var tvPath by rememberSaveable { mutableStateOf<String?>(null) }
                var returnTo by rememberSaveable { mutableStateOf(Screen.FILES) }
                // Dubbletter kan öppnas från Lagring eller direkt från listan till höger
                var dupReturn by rememberSaveable { mutableStateOf(Screen.STORAGE) }
                val openViewer: (ViewerKind, String) -> Unit = { kind, path ->
                    viewerPath = path
                    screen = when (kind) {
                        ViewerKind.IMAGE -> Screen.IMAGE
                        ViewerKind.PDF -> Screen.PDF
                        ViewerKind.TEXT -> Screen.TEXT
                        ViewerKind.VIDEO -> Screen.VIDEO
                        ViewerKind.DOCX -> Screen.DOCX
                    }
                }
                val back: () -> Unit = { screen = returnTo }

                LaunchedEffect(granted) { if (granted) filesVm.start() }
                // Fråga om internet om telefonen har nät men Milaffat inte får använda det
                var netBlocked by rememberSaveable { mutableStateOf(false) }
                var netAsked by rememberSaveable { mutableStateOf(false) }
                LaunchedEffect(granted, showSplash) {
                    if (!granted || showSplash || netAsked) return@LaunchedEffect
                    netAsked = true
                    netBlocked = app.milaffat.update.NetAccess.check(this@MainActivity) == app.milaffat.update.NetAccess.State.BLOCKED
                }
                if (netBlocked && granted && !showSplash) {
                    app.milaffat.ui.components.NetBlockedDialog(
                        onOpen = { netBlocked = false; app.milaffat.update.NetAccess.openAppSettings(this@MainActivity) },
                        onDismiss = { netBlocked = false },
                    )
                }
                val open by widgetOpen.collectAsStateWithLifecycle()
                LaunchedEffect(open, granted, showSplash) {
                    val w = open ?: return@LaunchedEffect
                    if (!granted || showSplash) return@LaunchedEffect
                    widgetOpen.value = null
                    val W = app.milaffat.widget.WidgetOpen
                    if (screen == Screen.VAULT && w != W.VAULT) vaultVm.close()
                    screen = when {
                        w.startsWith("path:") -> {
                            val p = runCatching { File(w.removePrefix("path:")).canonicalPath }.getOrDefault(w.removePrefix("path:"))
                            if (File(p).isDirectory) {
                                kotlinx.coroutines.withTimeoutOrNull(5000) { filesVm.roots.first { it.isNotEmpty() } }
                                filesVm.reveal(filesVm.active.value, p, select = false)
                            }
                            Screen.FILES
                        }
                        w == W.VAULT -> Screen.VAULT
                        w == W.NETWORK -> Screen.NETWORK
                        w == W.STORAGE -> Screen.STORAGE
                        w == W.WIFI -> Screen.WIFI
                        else -> Screen.FILES
                    }
                }
                LaunchedEffect(Unit) { if (!BuildConfig.DEBUG) UpdateCenter.autoCheck(this) }

                when {
                    showSplash -> SplashScreen { showSplash = false }
                    !granted -> PermissionScreen { granted = true }
                    else -> {
                        BackHandler(enabled = screen != Screen.FILES && screen != Screen.TEXT && screen != Screen.NETWORK && screen != Screen.VAULT && screen != Screen.BACKUP) {
                            screen = when (screen) {
                                Screen.ABOUT, Screen.MANUAL, Screen.OPEN_WITH -> Screen.SETTINGS
                                Screen.IMAGE, Screen.PDF, Screen.VIDEO, Screen.DOCX -> returnTo
                                Screen.SHARE, Screen.DIRECT -> Screen.TV
                                Screen.DUPLICATES -> dupReturn
                                else -> Screen.FILES
                            }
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
                                    onOpenNetwork = { screen = Screen.NETWORK },
                                    onOpenTv = { tvPath = it; screen = Screen.TV },
                                    onOpenStorage = { screen = Screen.STORAGE },
                                    onOpenDuplicates = { folder -> storageVm.openFor(folder); dupReturn = Screen.FILES; screen = Screen.DUPLICATES },
                                    onOpenVault = { sel -> vaultVm.setPending(sel); screen = Screen.VAULT },
                                    onOpenBackup = { screen = Screen.BACKUP },
                                    onOpenViewer = { kind, path -> returnTo = Screen.FILES; openViewer(kind, path) },
                                )
                                Screen.NETWORK -> NetworkScreen(
                                    netVm,
                                    onBack = { screen = Screen.FILES },
                                    onOpenFile = { path ->
                                        val ext = File(path).extension.lowercase()
                                        val kind = Viewers.kindFor(ext)
                                        when {
                                            ext in MediaFormats.audio -> AudioPlayer.playFolder(this@MainActivity, path, listOf(path))
                                            kind != null -> { returnTo = Screen.NETWORK; openViewer(kind, path) }
                                            else -> Intents.open(this@MainActivity, File(path))
                                        }
                                    },
                                )
                                Screen.SETTINGS -> SettingsScreen(
                                    onBack = { screen = Screen.FILES },
                                    onAbout = { screen = Screen.ABOUT },
                                    onManual = { screen = Screen.MANUAL },
                                    onOpenWith = { screen = Screen.OPEN_WITH },
                                )
                                Screen.OPEN_WITH -> app.milaffat.ui.settings.OpenWithScreen(onBack = { screen = Screen.SETTINGS })
                                Screen.ABOUT -> AboutScreen(onBack = { screen = Screen.SETTINGS })
                                Screen.MANUAL -> app.milaffat.ui.settings.ManualScreen(onBack = { screen = Screen.SETTINGS })
                                Screen.IMAGE -> ImageViewerScreen(viewerPath) { back() }
                                Screen.PDF -> PdfViewerScreen(viewerPath) { back() }
                                Screen.TEXT -> TextEditorScreen(viewerPath) { back() }
                                Screen.WIFI -> WifiShareScreen { screen = Screen.FILES }
                                Screen.TV -> TvScreen(
                                    tvPath,
                                    onShareScreen = { screen = Screen.SHARE },
                                    onDirect = { screen = Screen.DIRECT },
                                ) { screen = Screen.FILES }
                                Screen.STORAGE -> app.milaffat.ui.storage.StorageScreen(
                                    storageVm,
                                    onBack = { screen = Screen.FILES },
                                    onDuplicates = { storageVm.openFor(null); dupReturn = Screen.STORAGE; screen = Screen.DUPLICATES },
                                    onShowFile = { p -> filesVm.reveal(filesVm.active.value, p); screen = Screen.FILES },
                                )
                                Screen.BACKUP -> app.milaffat.ui.backup.BackupScreen { screen = Screen.FILES }
                                Screen.VAULT -> app.milaffat.ui.vault.VaultScreen(
                                    vaultVm,
                                    onBack = { filesVm.reloadAll(); screen = Screen.FILES },
                                    onOpenFile = { path ->
                                        val ext = File(path).extension.lowercase()
                                        val kind = Viewers.kindFor(ext)
                                        when {
                                            ext in MediaFormats.audio -> AudioPlayer.playFolder(this@MainActivity, path, listOf(path))
                                            kind != null -> { returnTo = Screen.VAULT; openViewer(kind, path) }
                                            else -> Intents.open(this@MainActivity, File(path))
                                        }
                                    },
                                )
                                Screen.DUPLICATES -> app.milaffat.ui.storage.DuplicatesScreen(storageVm) { screen = dupReturn }
                                Screen.SHARE -> ScreenShareScreen { screen = Screen.TV }
                                Screen.DIRECT -> DirectTvScreen(onBack = { screen = Screen.TV }, onPickFile = { screen = Screen.FILES })
                                Screen.VIDEO -> VideoPlayerScreen(viewerPath) { back() }
                                Screen.DOCX -> DocxViewerScreen(viewerPath) { back() }
                            }
                        }
                    }
                }
            }
        }
    }

    override fun onStop() {
        super.onStop()
        // Valvet låses när appen inte syns
        if (!isChangingConfigurations) vaultVm.lock()
    }

    override fun onResume() {
        super.onResume()
        // Uppdatera listorna när man kommer tillbaka till appen (filer kan ha ändrats)
        if (hasStorageAccess(this)) filesVm.reloadAll()
    }
}
