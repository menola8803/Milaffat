package app.milaffat.tv

import app.milaffat.fs.Intents
import io.ktor.http.HttpStatusCode
import io.ktor.server.application.install
import io.ktor.server.cio.CIO
import io.ktor.server.engine.EmbeddedServer
import io.ktor.server.engine.embeddedServer
import io.ktor.server.plugins.autohead.AutoHeadResponse
import io.ktor.server.plugins.partialcontent.PartialContent
import io.ktor.server.response.header
import io.ktor.server.response.respond
import io.ktor.server.http.content.LocalFileContent
import io.ktor.http.ContentType
import io.ktor.server.response.respondText
import io.ktor.server.routing.get
import io.ktor.server.routing.routing
import java.io.File
import java.net.ServerSocket
import java.net.URLEncoder
import java.security.SecureRandom
import java.util.concurrent.ConcurrentHashMap

/**
 * Liten webbserver som bara lämnar ut filer som skickats till TV:n.
 * Varje fil får en slumpad nyckel i adressen, så inget annat på telefonen går att nå.
 */
object MediaServer {
    private var server: EmbeddedServer<*, *>? = null
    private val files = ConcurrentHashMap<String, File>()
    private val random = SecureRandom()
    var port: Int = 0
        private set

    @Synchronized
    fun ensureStarted(): Int {
        if (server != null) return port
        port = ServerSocket(0).use { it.localPort }
        server = embeddedServer(CIO, port = port, host = "0.0.0.0") {
            install(PartialContent)
            install(AutoHeadResponse)
            routing {
                get("/m/{key}/{name}") {
                    val f = files[call.parameters["key"]]
                    if (f == null || !f.isFile) {
                        call.respondText("", status = HttpStatusCode.NotFound)
                        return@get
                    }
                    // Rubriker som många DLNA-TV vill ha
                    call.response.header("transferMode.dlna.org", "Streaming")
                    call.response.header("contentFeatures.dlna.org", dlnaFeatures)
                    val type = runCatching { ContentType.parse(Intents.mimeOf(f)) }.getOrDefault(ContentType.Application.OctetStream)
                    call.respond(LocalFileContent(f, type))
                }
            }
        }.start(wait = false)
        return port
    }

    /** Gör filen nåbar och returnerar adressen, eller null om telefonen saknar nätverksadress. */
    fun publish(file: File, ip: String?): String? {
        val host = ip ?: return null
        val p = ensureStarted()
        val key = ByteArray(12).also { random.nextBytes(it) }.joinToString("") { "%02x".format(it) }
        files[key] = file
        val name = URLEncoder.encode(file.name, "UTF-8").replace("+", "%20")
        return "http://$host:$p/m/$key/$name"
    }

    @Synchronized
    fun stop() {
        files.clear()
        server?.stop(200, 500)
        server = null
    }

    const val dlnaFeatures = "DLNA.ORG_OP=01;DLNA.ORG_CI=0;DLNA.ORG_FLAGS=01700000000000000000000000000000"

}
