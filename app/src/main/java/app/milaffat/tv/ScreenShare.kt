package app.milaffat.tv

import app.milaffat.wifi.WifiServer
import io.ktor.http.ContentType
import io.ktor.http.HttpStatusCode
import io.ktor.http.CacheControl
import io.ktor.server.cio.CIO
import io.ktor.server.engine.EmbeddedServer
import io.ktor.server.engine.embeddedServer
import io.ktor.server.response.cacheControl
import io.ktor.server.response.respondBytes
import io.ktor.server.response.respondBytesWriter
import io.ktor.server.response.respondRedirect
import io.ktor.server.response.respondText
import io.ktor.server.routing.get
import io.ktor.server.routing.routing
import io.ktor.utils.io.writeFully
import io.ktor.utils.io.writeStringUtf8
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.isActive
import java.net.ServerSocket
import java.util.concurrent.atomic.AtomicLong
import java.util.concurrent.atomic.AtomicReference
import kotlin.coroutines.coroutineContext

enum class ShareQuality(val label: String, val shortSide: Int, val jpeg: Int) {
    P720("720p", 720, 70),
    P1080("1080p", 1080, 80),
}

data class ShareState(
    val running: Boolean = false,
    val paused: Boolean = false,
    val startedAt: Long = 0,
    val frames: Long = 0,
    val viewers: Int = 0,
    val url: String? = null,
    val quality: ShareQuality = ShareQuality.P720,
    val error: String? = null,
)

/**
 * Inbyggd skärmdelning: telefonens skärm visas i TV:ns (eller datorns) webbläsare.
 * Bilderna kommer från [ScreenShareService]. Här finns webbservern som lämnar ut dem.
 */
object ScreenShare {
    const val PREFERRED_PORT = 8081

    private val _state = MutableStateFlow(ShareState())
    val state: StateFlow<ShareState> = _state

    private val latest = AtomicReference<ByteArray?>(null)
    private val frameNo = AtomicLong(0)
    private var server: EmbeddedServer<*, *>? = null
    var port = 0
        private set

    fun setQuality(q: ShareQuality) = _state.update { it.copy(quality = q) }

    fun setPaused(p: Boolean) = _state.update { it.copy(paused = p) }

    fun setError(e: String?) = _state.update { it.copy(error = e) }

    /** Ny bild från skärmen (JPEG). */
    fun publishFrame(jpeg: ByteArray) {
        if (_state.value.paused) return
        latest.set(jpeg)
        val n = frameNo.incrementAndGet()
        if (n % 10 == 0L || n < 3) _state.update { it.copy(frames = n) }
    }

    fun latestFrame(): ByteArray? = latest.get()

    /** Startar webbservern. Returnerar adressen som ska öppnas på TV:n. */
    @Synchronized
    fun startServer(): String? {
        if (server == null) {
            port = runCatching { ServerSocket(PREFERRED_PORT).use { it.localPort } }.getOrElse { ServerSocket(0).use { s -> s.localPort } }
            server = embeddedServer(CIO, port = port, host = "0.0.0.0") {
                routing {
                    get("/") { call.respondRedirect("/skarm") }
                    get("/skarm") { call.respondText(PAGE, ContentType.Text.Html) }
                    get("/skarm.jpg") {
                        val f = latest.get()
                        call.response.cacheControl(CacheControl.NoStore(null))
                        if (f == null) call.respondText("", status = HttpStatusCode.NoContent)
                        else call.respondBytes(f, ContentType.Image.JPEG)
                    }
                    get("/skarm.mjpg") {
                        _state.update { it.copy(viewers = it.viewers + 1) }
                        try {
                            call.respondBytesWriter(ContentType.parse("multipart/x-mixed-replace; boundary=milaffat")) {
                                var sent = -1L
                                while (coroutineContext.isActive && _state.value.running) {
                                    val n = frameNo.get()
                                    val f = latest.get()
                                    if (f != null && n != sent) {
                                        writeStringUtf8("--milaffat\r\nContent-Type: image/jpeg\r\nContent-Length: ${f.size}\r\n\r\n")
                                        writeFully(f)
                                        writeStringUtf8("\r\n")
                                        flush()
                                        sent = n
                                    }
                                    delay(40)
                                }
                            }
                        } finally {
                            _state.update { it.copy(viewers = (it.viewers - 1).coerceAtLeast(0)) }
                        }
                    }
                }
            }.start(wait = false)
        }
        val url = WifiServer.localIp()?.let { "http://$it:$port/skarm" }
        _state.update { it.copy(url = url) }
        return url
    }

    fun markStarted() = _state.update { it.copy(running = true, paused = false, startedAt = System.currentTimeMillis(), frames = 0, error = null) }

    @Synchronized
    fun stopAll() {
        _state.update { it.copy(running = false, paused = false, viewers = 0) }
        latest.set(null)
        frameNo.set(0)
        server?.stop(100, 300)
        server = null
    }

    /** Webbsidan för TV:n. Hämtar nya bilder i en loop (fungerar i de flesta TV-webbläsare). */
    private val PAGE = """<!doctype html><html><head><meta charset="utf-8"><title>Milaffat</title>
<meta name="viewport" content="width=device-width,initial-scale=1">
<style>html,body{margin:0;height:100%;background:#000;overflow:hidden}
#s{position:absolute;inset:0;width:100%;height:100%;object-fit:contain}
#w{position:absolute;inset:0;display:flex;align-items:center;justify-content:center;color:#C9A35A;font:28px Georgia,serif}</style></head>
<body><div id="w">Milaffat · väntar på bild…</div><img id="s" alt="">
<script>
var img=document.getElementById('s'),w=document.getElementById('w'),busy=false;
function next(){ if(busy) return; busy=true; var n=new Image();
 n.onload=function(){ img.src=n.src; w.style.display='none'; busy=false; setTimeout(next,60); };
 n.onerror=function(){ busy=false; setTimeout(next,800); };
 n.src='/skarm.jpg?t='+Date.now(); }
next();
</script></body></html>"""
}
