package app.milaffat.tv

import android.content.Context
import android.net.wifi.WifiManager
import androidx.mediarouter.media.MediaRouteSelector
import androidx.mediarouter.media.MediaRouter
import app.milaffat.fs.Intents
import app.milaffat.wifi.WifiServer
import com.google.android.gms.cast.CastMediaControlIntent
import com.google.android.gms.cast.MediaInfo
import com.google.android.gms.cast.MediaLoadRequestData
import com.google.android.gms.cast.MediaMetadata
import com.google.android.gms.cast.MediaSeekOptions
import com.google.android.gms.cast.framework.CastContext
import com.google.android.gms.cast.framework.CastSession
import com.google.android.gms.cast.framework.SessionManagerListener
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.io.File

sealed interface TvTarget {
    val id: String
    val name: String
    val subtitle: String
}

data class DlnaTarget(val device: DlnaDevice) : TvTarget {
    override val id get() = device.location
    override val name get() = device.name
    override val subtitle get() = listOf("DLNA", device.model).filter { it.isNotBlank() }.joinToString(" · ")
}

data class CastTarget(val routeId: String, override val name: String, val description: String) : TvTarget {
    override val id get() = routeId
    override val subtitle get() = listOf("Chromecast", description).filter { it.isNotBlank() }.joinToString(" · ")
}

data class TvState(
    val devices: List<TvTarget> = emptyList(),
    val searching: Boolean = false,
    val active: TvTarget? = null,
    val title: String? = null,
    val isImage: Boolean = false,
    val playing: Boolean = false,
    val position: Long = 0,
    val duration: Long = 0,
    val sending: Boolean = false,
    val error: String? = null,
)

/** Skickar bilder, video och musik till TV via DLNA eller Chromecast. */
object TvCenter {
    private val _state = MutableStateFlow(TvState())
    val state: StateFlow<TvState> = _state

    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Main)
    private var searchJob: Job? = null
    private var pollJob: Job? = null
    private var router: MediaRouter? = null
    private var castContext: CastContext? = null

    private val castSelector: MediaRouteSelector by lazy {
        MediaRouteSelector.Builder()
            .addControlCategory(CastMediaControlIntent.categoryForCast(CastMediaControlIntent.DEFAULT_MEDIA_RECEIVER_APPLICATION_ID))
            .build()
    }

    private val routerCallback = object : MediaRouter.Callback() {
        override fun onRouteAdded(r: MediaRouter, route: MediaRouter.RouteInfo) = refreshCast()
        override fun onRouteRemoved(r: MediaRouter, route: MediaRouter.RouteInfo) = refreshCast()
        override fun onRouteChanged(r: MediaRouter, route: MediaRouter.RouteInfo) = refreshCast()
    }

    private fun refreshCast() {
        val r = router ?: return
        val casts = r.routes.filter { !it.isDefault && !it.isBluetooth && it.matchesSelector(castSelector) && it.isEnabled }
            .map { CastTarget(it.id, it.name, it.description.orEmpty()) }
        _state.update { s -> s.copy(devices = s.devices.filterNot { it is CastTarget } + casts) }
    }

    /** Sök efter TV i nätverket. Anropas när TV-skärmen öppnas. */
    fun startSearch(context: Context) {
        val app = context.applicationContext
        if (castContext == null) castContext = runCatching { CastContext.getSharedInstance(app) }.getOrNull()
        if (castContext != null && router == null) {
            router = MediaRouter.getInstance(app)
            router?.addCallback(castSelector, routerCallback, MediaRouter.CALLBACK_FLAG_REQUEST_DISCOVERY)
        }
        refreshCast()
        if (searchJob?.isActive == true) return
        searchJob = scope.launch {
            _state.update { it.copy(searching = true) }
            val wifi = app.getSystemService(Context.WIFI_SERVICE) as WifiManager
            val lock = wifi.createMulticastLock("milaffat-tv").apply { setReferenceCounted(false) }
            try {
                lock.acquire()
                while (isActive) {
                    withContext(Dispatchers.IO) {
                        runCatching {
                            Dlna.discover(3000) { d -> addDlna(d) }
                        }
                    }
                    _state.update { it.copy(searching = false) }
                    delay(10_000)
                }
            } finally {
                runCatching { lock.release() }
            }
        }
    }

    private fun addDlna(d: DlnaDevice) = _state.update { s ->
        if (s.devices.any { it.id == d.location }) s else s.copy(devices = s.devices + DlnaTarget(d))
    }

    /** Lägg till en mottagare direkt från dess beskrivningsadress (används av testerna). */
    suspend fun addByLocation(location: String) = withContext(Dispatchers.IO) { addDlna(Dlna.describe(location)) }

    fun stopSearch() {
        searchJob?.cancel()
        searchJob = null
        router?.removeCallback(routerCallback)
        router = null
        _state.update { it.copy(searching = false) }
    }

    /** Skicka en fil till en TV. */
    fun send(context: Context, target: TvTarget, file: File) {
        val mime = Intents.mimeOf(file)
        val url = MediaServer.publish(file, WifiServer.localIp())
        if (url == null) {
            _state.update { it.copy(error = "Ingen WiFi-anslutning") }
            return
        }
        pollJob?.cancel()
        _state.update {
            it.copy(
                active = target, title = file.name, isImage = mime.startsWith("image"),
                sending = true, error = null, position = 0, duration = 0, playing = false,
            )
        }
        when (target) {
            is DlnaTarget -> scope.launch {
                val r = withContext(Dispatchers.IO) {
                    runCatching {
                        runCatching { Dlna.stop(target.device) }
                        Dlna.setUri(target.device, url, file.name, mime)
                        Dlna.play(target.device)
                    }
                }
                r.onSuccess {
                    _state.update { it.copy(sending = false, playing = true) }
                    pollDlna(target.device)
                }.onFailure { e -> _state.update { it.copy(sending = false, error = e.message ?: "Fel") } }
            }
            is CastTarget -> sendCast(context, target, url, file.name, mime)
        }
    }

    private fun pollDlna(d: DlnaDevice) {
        pollJob = scope.launch {
            while (isActive) {
                delay(1000)
                val r = withContext(Dispatchers.IO) { runCatching { Dlna.position(d) to Dlna.state(d) } }.getOrNull() ?: continue
                val (pos, st) = r
                _state.update {
                    it.copy(
                        position = pos.first, duration = pos.second,
                        playing = st == "PLAYING" || st == "TRANSITIONING",
                    )
                }
            }
        }
    }

    // ---- Chromecast ----

    private fun castSession(): CastSession? = castContext?.sessionManager?.currentCastSession

    private fun sendCast(context: Context, target: CastTarget, url: String, title: String, mime: String) {
        val cc = castContext ?: run {
            _state.update { it.copy(sending = false, error = "Chromecast saknas på telefonen") }
            return
        }
        val load = { session: CastSession ->
            val type = when {
                mime.startsWith("video") -> MediaMetadata.MEDIA_TYPE_MOVIE
                mime.startsWith("audio") -> MediaMetadata.MEDIA_TYPE_MUSIC_TRACK
                else -> MediaMetadata.MEDIA_TYPE_PHOTO
            }
            val meta = MediaMetadata(type).apply { putString(MediaMetadata.KEY_TITLE, title) }
            val info = MediaInfo.Builder(url)
                .setStreamType(MediaInfo.STREAM_TYPE_BUFFERED)
                .setContentType(mime)
                .setMetadata(meta)
                .build()
            session.remoteMediaClient?.load(MediaLoadRequestData.Builder().setMediaInfo(info).setAutoplay(true).build())
            _state.update { it.copy(sending = false, playing = true) }
            pollCast()
        }
        val current = castSession()
        if (current != null && current.isConnected && current.castDevice?.deviceId != null &&
            router?.selectedRoute?.id == target.routeId
        ) {
            load(current)
            return
        }
        val listener = object : SessionManagerListener<CastSession> {
            override fun onSessionStarted(s: CastSession, id: String) { cc.sessionManager.removeSessionManagerListener(this, CastSession::class.java); load(s) }
            override fun onSessionResumed(s: CastSession, was: Boolean) { cc.sessionManager.removeSessionManagerListener(this, CastSession::class.java); load(s) }
            override fun onSessionStartFailed(s: CastSession, err: Int) {
                cc.sessionManager.removeSessionManagerListener(this, CastSession::class.java)
                _state.update { it.copy(sending = false, error = "Kunde inte ansluta ($err)") }
            }
            override fun onSessionStarting(s: CastSession) {}
            override fun onSessionEnding(s: CastSession) {}
            override fun onSessionEnded(s: CastSession, err: Int) {}
            override fun onSessionResuming(s: CastSession, id: String) {}
            override fun onSessionResumeFailed(s: CastSession, err: Int) {}
            override fun onSessionSuspended(s: CastSession, reason: Int) {}
        }
        cc.sessionManager.addSessionManagerListener(listener, CastSession::class.java)
        val r = router ?: MediaRouter.getInstance(context.applicationContext).also { router = it }
        r.routes.firstOrNull { it.id == target.routeId }?.let { r.selectRoute(it) }
            ?: _state.update { it.copy(sending = false, error = "TV:n hittades inte") }
    }

    private fun pollCast() {
        pollJob?.cancel()
        pollJob = scope.launch {
            while (isActive) {
                delay(1000)
                val c = castSession()?.remoteMediaClient ?: continue
                _state.update {
                    it.copy(
                        position = c.approximateStreamPosition / 1000,
                        duration = c.streamDuration / 1000,
                        playing = c.isPlaying || c.isBuffering,
                    )
                }
            }
        }
    }

    // ---- Styrning ----

    fun togglePause() {
        val s = _state.value
        when (val t = s.active) {
            is DlnaTarget -> scope.launch(Dispatchers.IO) {
                runCatching { if (s.playing) Dlna.pause(t.device) else Dlna.play(t.device) }
            }
            is CastTarget -> castSession()?.remoteMediaClient?.let { if (s.playing) it.pause() else it.play() }
            null -> return
        }
        _state.update { it.copy(playing = !s.playing) }
    }

    fun seek(seconds: Long) {
        when (val t = _state.value.active) {
            is DlnaTarget -> scope.launch(Dispatchers.IO) { runCatching { Dlna.seek(t.device, seconds) } }
            is CastTarget -> castSession()?.remoteMediaClient?.seek(MediaSeekOptions.Builder().setPosition(seconds * 1000).build())
            null -> return
        }
        _state.update { it.copy(position = seconds) }
    }

    fun stop() {
        pollJob?.cancel()
        when (val t = _state.value.active) {
            is DlnaTarget -> scope.launch(Dispatchers.IO) { runCatching { Dlna.stop(t.device) } }
            is CastTarget -> runCatching { castContext?.sessionManager?.endCurrentSession(true) }
            null -> {}
        }
        _state.update { it.copy(active = null, title = null, playing = false, position = 0, duration = 0, sending = false) }
    }

    fun clearError() = _state.update { it.copy(error = null) }
}
