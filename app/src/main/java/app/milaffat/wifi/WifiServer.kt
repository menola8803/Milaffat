package app.milaffat.wifi

import android.content.Context
import app.milaffat.data.Settings
import app.milaffat.fs.FileOps
import app.milaffat.fs.Storage
import io.ktor.http.ContentDisposition
import io.ktor.http.ContentType
import io.ktor.http.HttpHeaders
import io.ktor.http.HttpStatusCode
import io.ktor.server.application.ApplicationCall
import io.ktor.server.cio.CIO
import io.ktor.server.engine.EmbeddedServer
import io.ktor.server.engine.embeddedServer
import io.ktor.server.plugins.origin
import io.ktor.server.request.receiveStream
import io.ktor.server.response.header
import io.ktor.server.response.respondBytes
import io.ktor.server.response.respondFile
import io.ktor.server.response.respondText
import io.ktor.server.routing.delete
import io.ktor.server.routing.get
import io.ktor.server.routing.post
import io.ktor.server.routing.put
import io.ktor.server.routing.routing
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.withContext
import org.json.JSONArray
import org.json.JSONObject
import java.io.File
import java.net.Inet4Address
import java.net.NetworkInterface
import java.security.SecureRandom
import java.util.UUID
import java.util.concurrent.ConcurrentHashMap

data class WifiState(
    val running: Boolean = false,
    val url: String? = null,
    val pin: String = "",
    val clients: Int = 0,
    val activity: List<String> = emptyList(),
    val error: String? = null,
)

/**
 * Inbyggd webbserver (Ktor CIO) som visar telefonens filer i datorns webbläsare.
 * Skyddas med en PIN som slumpas varje gång servern startar.
 */
object WifiServer {
    private val _state = MutableStateFlow(WifiState())
    val state: StateFlow<WifiState> = _state.asStateFlow()

    private var server: EmbeddedServer<*, *>? = null
    private val tokens = ConcurrentHashMap.newKeySet<String>()
    private val seen = ConcurrentHashMap<String, Long>()
    private val random = SecureRandom()
    private var roots: List<File> = emptyList()
    private var html: ByteArray = ByteArray(0)

    @Synchronized
    fun start(context: Context) {
        if (server != null) return
        val s = Settings.state.value
        roots = Storage.roots(context).map { File(it.path) }
        html = context.assets.open("web/index.html").use { it.readBytes() }
        val pin = (1000 + random.nextInt(9000)).toString()
        tokens.clear()
        seen.clear()
        try {
            server = embeddedServer(CIO, port = s.wifiPort, host = "0.0.0.0") {
                routing {
                    get("/") { call.respondBytes(html, ContentType.Text.Html) }
                    post("/api/login") {
                        val given = call.request.queryParameters["pin"]
                        if (given == _state.value.pin) {
                            val t = UUID.randomUUID().toString()
                            tokens += t
                            touch(call)
                            log("Ny anslutning från ${call.request.origin.remoteHost}")
                            call.respondText(JSONObject().put("token", t).put("readOnly", Settings.state.value.wifiReadOnly).toString(), ContentType.Application.Json)
                        } else {
                            call.respondText("{}", ContentType.Application.Json, HttpStatusCode.Unauthorized)
                        }
                    }
                    get("/api/roots") {
                        if (!auth(call)) return@get
                        val arr = JSONArray()
                        Storage.roots(context).forEach {
                            arr.put(JSONObject().put("name", it.label).put("path", it.path).put("free", it.free).put("total", it.total))
                        }
                        call.respondText(arr.toString(), ContentType.Application.Json)
                    }
                    get("/api/list") {
                        if (!auth(call)) return@get
                        val dir = safe(call.request.queryParameters["path"]) ?: return@get call.respondText("", status = HttpStatusCode.Forbidden)
                        val list = withContext(Dispatchers.IO) { FileOps.list(dir.absolutePath, Settings.state.value) }
                        val arr = JSONArray()
                        list.forEach {
                            arr.put(
                                JSONObject().put("name", it.name).put("path", it.path).put("dir", it.isDir)
                                    .put("size", it.size).put("modified", it.modified)
                            )
                        }
                        call.respondText(arr.toString(), ContentType.Application.Json)
                    }
                    get("/api/file") {
                        if (!auth(call)) return@get
                        val f = safe(call.request.queryParameters["path"])
                        if (f == null || !f.isFile) return@get call.respondText("", status = HttpStatusCode.NotFound)
                        val inline = call.request.queryParameters["inline"] == "1"
                        call.response.header(
                            HttpHeaders.ContentDisposition,
                            (if (inline) ContentDisposition.Inline else ContentDisposition.Attachment)
                                .withParameter(ContentDisposition.Parameters.FileName, f.name).toString(),
                        )
                        if (!inline) log("Laddar ner ${f.name}")
                        call.respondFile(f)
                    }
                    put("/api/upload") {
                        if (!auth(call) || !writable(call)) return@put
                        val dir = safe(call.request.queryParameters["path"])
                        val name = call.request.queryParameters["name"].orEmpty()
                        if (dir == null || !dir.isDirectory || !FileOps.isValidName(name)) {
                            return@put call.respondText("", status = HttpStatusCode.BadRequest)
                        }
                        val target = FileOps.uniqueTarget(dir, name)
                        withContext(Dispatchers.IO) {
                            call.receiveStream().use { input -> target.outputStream().use { input.copyTo(it, 256 * 1024) } }
                        }
                        log("Laddade upp ${target.name}")
                        call.respondText("{}", ContentType.Application.Json)
                    }
                    post("/api/mkdir") {
                        if (!auth(call) || !writable(call)) return@post
                        val dir = safe(call.request.queryParameters["path"])
                        val name = call.request.queryParameters["name"].orEmpty()
                        if (dir == null || !FileOps.isValidName(name)) return@post call.respondText("", status = HttpStatusCode.BadRequest)
                        val ok = File(dir, name).mkdirs()
                        call.respondText("{}", ContentType.Application.Json, if (ok) HttpStatusCode.OK else HttpStatusCode.Conflict)
                    }
                    delete("/api/file") {
                        if (!auth(call) || !writable(call)) return@delete
                        val f = safe(call.request.queryParameters["path"])
                        if (f == null || roots.any { it.canonicalPath == f.canonicalPath }) {
                            return@delete call.respondText("", status = HttpStatusCode.Forbidden)
                        }
                        withContext(Dispatchers.IO) { FileOps.deleteRecursive(f) }
                        log("Tog bort ${f.name}")
                        call.respondText("{}", ContentType.Application.Json)
                    }
                }
            }.start(wait = false)
            _state.value = WifiState(running = true, url = "http://${localIp() ?: "0.0.0.0"}:${s.wifiPort}", pin = pin)
        } catch (e: Exception) {
            server = null
            _state.value = WifiState(running = false, error = e.message ?: e.javaClass.simpleName)
        }
    }

    @Synchronized
    fun stop() {
        val s = server ?: return
        server = null
        Thread { runCatching { s.stop(300, 1000) } }.start()
        tokens.clear()
        _state.value = WifiState()
    }

    fun refreshAddress() {
        val st = _state.value
        if (!st.running) return
        _state.update { it.copy(url = "http://${localIp() ?: "0.0.0.0"}:${Settings.state.value.wifiPort}") }
    }

    private suspend fun auth(call: ApplicationCall): Boolean {
        val t = call.request.headers["X-Token"] ?: call.request.queryParameters["t"]
        if (t != null && t in tokens) {
            touch(call)
            return true
        }
        call.respondText("{}", ContentType.Application.Json, HttpStatusCode.Unauthorized)
        return false
    }

    private suspend fun writable(call: ApplicationCall): Boolean {
        if (!Settings.state.value.wifiReadOnly) return true
        call.respondText("{}", ContentType.Application.Json, HttpStatusCode.Forbidden)
        return false
    }

    /** Godkänner bara sökvägar inne i telefonens lagring. */
    private fun safe(path: String?): File? {
        if (path.isNullOrEmpty()) return null
        val f = File(path)
        val cp = runCatching { f.canonicalPath }.getOrNull() ?: return null
        return if (roots.any { r -> val rp = r.canonicalPath; cp == rp || cp.startsWith("$rp/") }) f else null
    }

    private fun touch(call: ApplicationCall) {
        val now = System.currentTimeMillis()
        seen[call.request.origin.remoteHost] = now
        seen.entries.removeIf { now - it.value > 120_000 }
        if (_state.value.clients != seen.size) _state.update { it.copy(clients = seen.size) }
    }

    private fun log(text: String) {
        _state.update { it.copy(activity = (listOf(text) + it.activity).take(8)) }
    }

    fun localIp(): String? = runCatching {
        NetworkInterface.getNetworkInterfaces().toList()
            .filter { it.isUp && !it.isLoopback }
            .sortedBy { if (it.name.startsWith("wlan")) 0 else if (it.name.startsWith("ap") || it.name.startsWith("swlan")) 1 else 2 }
            .flatMap { it.inetAddresses.toList() }
            .firstOrNull { it is Inet4Address && it.isSiteLocalAddress }
            ?.hostAddress
    }.getOrNull()
}
