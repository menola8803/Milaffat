package app.milaffat.data

import android.content.Context
import android.content.SharedPreferences
import androidx.appcompat.app.AppCompatDelegate
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update

enum class ThemeMode { AUTO, DARK, LIGHT }
enum class SortBy { NAME, EXTENSION, SIZE, DATE }
enum class RowHeight { COMPACT, MEDIUM, LARGE }

data class AppSettings(
    val themeMode: ThemeMode = ThemeMode.AUTO,
    val showHidden: Boolean = false,
    val sortBy: SortBy = SortBy.NAME,
    val sortReverse: Boolean = false,
    val foldersFirst: Boolean = true,
    val rowHeight: RowHeight = RowHeight.MEDIUM,
    val rememberLocation: Boolean = true,
    val backTwice: Boolean = true,
    val vibrate: Boolean = true,
    val dualPane: Boolean = true,
    val lastFocus0: String? = null,
    val lastFocus1: String? = null,
    val wifiPort: Int = 8080,
    val wifiReadOnly: Boolean = false,
    val autoUpdate: Boolean = true,
    val lastUpdateCheck: Long = 0L,
    /** Google Drive under Nätverk. Av från början. */
    val googleDrive: Boolean = false,
)

/** Enkla inställningar som sparas i SharedPreferences och exponeras som StateFlow. */
object Settings {
    private lateinit var sp: SharedPreferences
    private val _state = MutableStateFlow(AppSettings())
    val state: StateFlow<AppSettings> = _state.asStateFlow()

    fun init(context: Context) {
        sp = context.getSharedPreferences("milaffat", Context.MODE_PRIVATE)
        val d = AppSettings()
        _state.value = AppSettings(
            themeMode = enumOr(sp.getString("theme", null), d.themeMode),
            showHidden = sp.getBoolean("showHidden", d.showHidden),
            sortBy = enumOr(sp.getString("sortBy", null), d.sortBy),
            sortReverse = sp.getBoolean("sortReverse", d.sortReverse),
            foldersFirst = sp.getBoolean("foldersFirst", d.foldersFirst),
            rowHeight = enumOr(sp.getString("rowHeight", null), d.rowHeight),
            rememberLocation = sp.getBoolean("rememberLocation", d.rememberLocation),
            backTwice = sp.getBoolean("backTwice", d.backTwice),
            vibrate = sp.getBoolean("vibrate", d.vibrate),
            dualPane = sp.getBoolean("dualPane", d.dualPane),
            lastFocus0 = sp.getString("lastFocus0", null),
            lastFocus1 = sp.getString("lastFocus1", null),
            wifiPort = sp.getInt("wifiPort", d.wifiPort),
            wifiReadOnly = sp.getBoolean("wifiReadOnly", d.wifiReadOnly),
            autoUpdate = sp.getBoolean("autoUpdate", d.autoUpdate),
            googleDrive = sp.getBoolean("googleDrive", d.googleDrive),
            lastUpdateCheck = sp.getLong("lastUpdateCheck", 0L),
        )
        applyNightMode(_state.value.themeMode)
    }

    fun update(transform: (AppSettings) -> AppSettings) {
        val old = _state.value
        _state.update(transform)
        val s = _state.value
        sp.edit()
            .putString("theme", s.themeMode.name)
            .putBoolean("showHidden", s.showHidden)
            .putString("sortBy", s.sortBy.name)
            .putBoolean("sortReverse", s.sortReverse)
            .putBoolean("foldersFirst", s.foldersFirst)
            .putString("rowHeight", s.rowHeight.name)
            .putBoolean("rememberLocation", s.rememberLocation)
            .putBoolean("backTwice", s.backTwice)
            .putBoolean("vibrate", s.vibrate)
            .putBoolean("dualPane", s.dualPane)
            .putString("lastFocus0", s.lastFocus0)
            .putString("lastFocus1", s.lastFocus1)
            .putInt("wifiPort", s.wifiPort)
            .putBoolean("wifiReadOnly", s.wifiReadOnly)
            .putBoolean("autoUpdate", s.autoUpdate)
            .putBoolean("googleDrive", s.googleDrive)
            .putLong("lastUpdateCheck", s.lastUpdateCheck)
            .apply()
        if (old.themeMode != s.themeMode) applyNightMode(s.themeMode)
    }

    private fun applyNightMode(mode: ThemeMode) {
        AppCompatDelegate.setDefaultNightMode(
            when (mode) {
                ThemeMode.AUTO -> AppCompatDelegate.MODE_NIGHT_FOLLOW_SYSTEM
                ThemeMode.DARK -> AppCompatDelegate.MODE_NIGHT_YES
                ThemeMode.LIGHT -> AppCompatDelegate.MODE_NIGHT_NO
            }
        )
    }

    private inline fun <reified T : Enum<T>> enumOr(name: String?, default: T): T =
        name?.let { n -> enumValues<T>().firstOrNull { it.name == n } } ?: default
}
