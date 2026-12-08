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
    /** Telefonen har nät men Milaffat får inte använda det (mobildata/wifi avstängt för appen). */
    val blocked: Boolean = false,
    /** Telefonen har inget nät alls. */
    val offline: Boolean = false,
)

/** Delat läge för uppdateringen, används av Om-sidan och bannern på startsidan. */
object UpdateCenter {
    private val _state = MutableStateFlow(UpdateUi())
    val state: StateFlow<UpdateUi> = _state.asStateFlow()

    /** Sätts när appen startar, så att kontrollen kan se om nätet är stängt för appen. */
    @Volatile var appContext: Context? = null

    private suspend fun failure(e: Exception): UpdateUi {
        val ctx = appContext
        if (ctx != null && NetAccess.isNetworkError(e)) {
            when (NetAccess.check(ctx)) {
                NetAccess.State.BLOCKED -> return UpdateUi(error = true, blocked = true)
                NetAccess.State.NO_NETWORK -> return UpdateUi(error = true, offline = true)
                NetAccess.State.OK -> {}
            }
        }
        return UpdateUi(error = true, reason = reasonOf(e))
    }

    suspend fun check() {
        _state.value = UpdateUi(checking = true)
        _state.value = try {
            val r = Updater.latest()
            Settings.update { it.copy(lastUpdateCheck = System.currentTimeMillis()) }
            if (Updater.isNewer(r.version)) UpdateUi(available = r) else UpdateUi(upToDate = true)
        } catch (e: Exception) {
            failure(e)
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
        _state.update { it.copy(progress = 0, needPermission = false, error = false, blocked = false, offline = false) }
        try {
            val apk = Updater.download(context, r) { p -> _state.update { it.copy(progress = p) } }
            _state.update { it.copy(progress = null) }
            Updater.install(context, apk)
        } catch (e: Exception) {
            val f = failure(e)
            _state.update { it.copy(progress = null, error = true, reason = f.reason, blocked = f.blocked, offline = f.offline) }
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
