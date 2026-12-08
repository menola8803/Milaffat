package app.milaffat.update

import android.content.Context
import app.milaffat.data.Settings
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch

data class UpdateUi(
    val checking: Boolean = false,
    val available: Release? = null,
    val upToDate: Boolean = false,
    val progress: Int? = null,
    val error: Boolean = false,
    /** Varför det inte gick, t.ex. "HTTP 403" eller "ingen anslutning". */
    val reason: String? = null,
    val needPermission: Boolean = false,
)

/** Delat läge för uppdateringen, används av Om-sidan och bannern på startsidan. */
object UpdateCenter {
    private val _state = MutableStateFlow(UpdateUi())
    val state: StateFlow<UpdateUi> = _state.asStateFlow()

    suspend fun check() {
        _state.value = UpdateUi(checking = true)
        _state.value = try {
            val r = Updater.latest()
            Settings.update { it.copy(lastUpdateCheck = System.currentTimeMillis()) }
            if (Updater.isNewer(r.version)) UpdateUi(available = r) else UpdateUi(upToDate = true)
        } catch (e: Exception) {
            UpdateUi(error = true, reason = reasonOf(e))
        }
    }

    /** Söker själv högst en gång per dygn när appen öppnas. */
    fun autoCheck(scope: CoroutineScope) {
        val s = Settings.state.value
        if (!s.autoUpdate) return
        if (System.currentTimeMillis() - s.lastUpdateCheck < 24L * 3600 * 1000) return
        scope.launch { check() }
    }

    suspend fun downloadAndInstall(context: Context) {
        val r = _state.value.available ?: return
        if (!Updater.canInstall(context)) {
            _state.update { it.copy(needPermission = true) }
            Updater.openInstallPermission(context)
            return
        }
        _state.update { it.copy(progress = 0, needPermission = false, error = false) }
        try {
            val apk = Updater.download(context, r) { p -> _state.update { it.copy(progress = p) } }
            _state.update { it.copy(progress = null) }
            Updater.install(context, apk)
        } catch (e: Exception) {
            _state.update { it.copy(progress = null, error = true, reason = reasonOf(e)) }
        }
    }

    private fun reasonOf(e: Exception): String = when (e) {
        is java.net.UnknownHostException -> "ingen anslutning"
        is java.net.SocketTimeoutException -> "svarar inte"
        else -> e.message ?: e.javaClass.simpleName
    }.take(60)

    fun dismiss() {
        _state.update { it.copy(available = null) }
    }
}
