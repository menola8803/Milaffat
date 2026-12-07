package app.milaffat.tv

import android.annotation.SuppressLint
import android.content.Context
import android.net.wifi.WifiManager
import android.os.Build
import android.os.Handler
import android.os.Looper
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.update

data class DirectState(
    val starting: Boolean = false,
    val running: Boolean = false,
    val ssid: String? = null,
    val password: String? = null,
    val error: String? = null,
)

/** Direkt till TV utan router: telefonen startar ett eget lokalt WiFi-nät (utan internet). */
object DirectTv {
    private val _state = MutableStateFlow(DirectState())
    val state: StateFlow<DirectState> = _state
    private var reservation: WifiManager.LocalOnlyHotspotReservation? = null

    /** Text för QR-kod som TV:n eller en mobil kan skanna för att ansluta. */
    fun qrText(ssid: String, password: String?): String {
        fun e(s: String) = s.replace("\\", "\\\\").replace(";", "\\;").replace(",", "\\,").replace(":", "\\:").replace("\"", "\\\"")
        return if (password.isNullOrEmpty()) "WIFI:T:nopass;S:${e(ssid)};;" else "WIFI:T:WPA;S:${e(ssid)};P:${e(password)};;"
    }

    @SuppressLint("MissingPermission")
    fun start(context: Context) {
        if (_state.value.running || _state.value.starting) return
        val wifi = context.applicationContext.getSystemService(Context.WIFI_SERVICE) as WifiManager
        _state.value = DirectState(starting = true)
        try {
            wifi.startLocalOnlyHotspot(object : WifiManager.LocalOnlyHotspotCallback() {
                override fun onStarted(r: WifiManager.LocalOnlyHotspotReservation) {
                    reservation = r
                    var ssid: String? = null
                    var pass: String? = null
                    if (Build.VERSION.SDK_INT >= 30) {
                        r.softApConfiguration.let { c ->
                            ssid = if (Build.VERSION.SDK_INT >= 33) c.wifiSsid?.toString()?.trim('"') else @Suppress("DEPRECATION") c.ssid
                            pass = c.passphrase
                        }
                    } else {
                        @Suppress("DEPRECATION")
                        r.wifiConfiguration?.let { c -> ssid = c.SSID; pass = c.preSharedKey }
                    }
                    _state.value = DirectState(running = true, ssid = ssid, password = pass)
                }

                override fun onStopped() {
                    reservation = null
                    _state.value = DirectState()
                }

                override fun onFailed(reason: Int) {
                    reservation = null
                    _state.value = DirectState(error = when (reason) {
                        ERROR_TETHERING_DISALLOWED -> "Telefonen tillåter inte eget nät"
                        ERROR_INCOMPATIBLE_MODE -> "Stäng av surfzonen först"
                        ERROR_NO_CHANNEL -> "Ingen ledig WiFi-kanal"
                        else -> "Kunde inte starta nätet ($reason)"
                    })
                }
            }, Handler(Looper.getMainLooper()))
        } catch (e: Exception) {
            _state.value = DirectState(error = e.message ?: e.javaClass.simpleName)
        }
    }

    fun stop() {
        runCatching { reservation?.close() }
        reservation = null
        _state.update { DirectState() }
    }
}
