package app.milaffat.net

import android.accounts.Account
import android.app.PendingIntent
import android.content.Context
import com.google.android.gms.auth.api.identity.AuthorizationRequest
import com.google.android.gms.auth.api.identity.Identity
import com.google.android.gms.common.api.Scope
import com.google.android.gms.tasks.Tasks
import okhttp3.HttpUrl.Companion.toHttpUrl
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.RequestBody
import okhttp3.RequestBody.Companion.toRequestBody
import okhttp3.Response
import okio.BufferedSink
import okio.source
import org.json.JSONArray
import org.json.JSONObject
import java.io.IOException
import java.io.InputStream
import java.io.OutputStream
import java.text.SimpleDateFormat
import java.util.Locale
import java.util.TimeZone
import java.util.concurrent.TimeUnit

/** Inloggning till Google Drive via Googles egen inloggningsruta (ingen nyckel finns i appen). */
object DriveAuth {
    const val SCOPE = "https://www.googleapis.com/auth/drive"
    private lateinit var app: Context

    fun init(context: Context) { app = context.applicationContext }

    /** Google vill att användaren godkänner i en ruta. [intent] öppnar den. */
    class ConsentNeeded(val intent: PendingIntent) : IOException("Godkänn Google Drive i rutan som visas")

    fun request(account: String?): AuthorizationRequest = AuthorizationRequest.builder()
        .setRequestedScopes(listOf(Scope(SCOPE)))
        .apply { if (!account.isNullOrBlank()) setAccount(Account(account, "com.google")) }
        .build()

    /** Hämtar en åtkomstnyckel. Blockerar: kör på IO-tråd. */
    fun token(account: String?): String {
        val r = Tasks.await(Identity.getAuthorizationClient(app).authorize(request(account)), 30, TimeUnit.SECONDS)
        if (r.hasResolution()) throw ConsentNeeded(r.pendingIntent!!)
        return r.accessToken ?: throw IOException("Google gav ingen åtkomst")
    }
}

/**
 * Google Drive som en vanlig fjärrmapp. Sökvägar ("Foton/2026/a.jpg") översätts till Drives id
 * genom att leta upp ett namn i taget från "Min enhet".
 */
class DriveFs(
    private val token: () -> String,
    private val base: String = "https://www.googleapis.com",
    private val http: OkHttpClient = OkHttpClient.Builder()
        .connectTimeout(20, TimeUnit.SECONDS).readTimeout(60, TimeUnit.SECONDS).writeTimeout(60, TimeUnit.SECONDS).build(),
) : RemoteFs {

    constructor(conn: RemoteConn) : this({ DriveAuth.token(conn.user.ifBlank { conn.host }) })

    private var current: String? = null
    private val ids = HashMap<String, Pair<String, Boolean>>() // sökväg → (id, mapp)

    private fun auth(): String = current ?: token().also { current = it }

    private fun call(build: (Request.Builder) -> Request.Builder): Response {
        fun send(): Response = http.newCall(build(Request.Builder()).header("Authorization", "Bearer ${auth()}").build()).execute()
        var r = send()
        if (r.code == 401) {
            // Nyckeln har gått ut: hämta en ny och försök en gång till
            r.close(); current = null
            r = send()
        }
        if (!r.isSuccessful) {
            val msg = runCatching { JSONObject(r.body!!.string()).getJSONObject("error").getString("message") }.getOrNull()
            val code = r.code
            r.close()
            throw IOException("Google Drive: HTTP $code" + (msg?.let { " $it" } ?: ""))
        }
        return r
    }

    private fun json(build: (Request.Builder) -> Request.Builder): JSONObject = call(build).use { JSONObject(it.body!!.string()) }

    private fun esc(s: String) = s.replace("\\", "\\\\").replace("'", "\\'")

    private fun children(parentId: String): List<JSONObject> {
        val out = ArrayList<JSONObject>()
        var page: String? = null
        do {
            val url = "$base/drive/v3/files".toHttpUrl().newBuilder()
                .addQueryParameter("q", "'${esc(parentId)}' in parents and trashed = false")
                .addQueryParameter("fields", "nextPageToken,files(id,name,mimeType,size,modifiedTime)")
                .addQueryParameter("pageSize", "1000")
                .apply { page?.let { addQueryParameter("pageToken", it) } }
                .build()
            val o = json { it.url(url) }
            val a = o.optJSONArray("files") ?: JSONArray()
            for (i in 0 until a.length()) out.add(a.getJSONObject(i))
            page = o.optString("nextPageToken").ifEmpty { null }
        } while (page != null)
        return out
    }

    /** Id för en sökväg, eller null om den inte finns. */
    private fun resolve(path: String): Pair<String, Boolean>? {
        val p = RemotePath.clean(path)
        if (p.isEmpty()) return "root" to true
        ids[p]?.let { return it }
        val parent = resolve(RemotePath.parent(p)) ?: return null
        val name = RemotePath.name(p)
        val hit = children(parent.first).firstOrNull { it.getString("name") == name } ?: return null
        val v = hit.getString("id") to (hit.getString("mimeType") == FOLDER)
        ids[p] = v
        return v
    }

    private fun need(path: String) = resolve(path) ?: throw IOException("Finns inte: $path")

    override fun list(path: String): List<RemoteEntry> {
        val dir = need(path)
        val p = RemotePath.clean(path)
        return children(dir.first).map { o ->
            val name = o.getString("name")
            val isDir = o.getString("mimeType") == FOLDER
            val child = RemotePath.join(p, name)
            ids[child] = o.getString("id") to isDir
            RemoteEntry(name, child, isDir, o.optString("size").toLongOrNull() ?: 0L, parseTime(o.optString("modifiedTime")))
        }
    }

    override fun download(path: String, out: OutputStream) {
        val (id, isDir) = need(path)
        if (isDir) throw IOException("Är en mapp: $path")
        call { it.url("$base/drive/v3/files/$id?alt=media") }.use { r -> r.body!!.byteStream().copyTo(out, 64 * 1024) }
    }

    override fun upload(input: InputStream, size: Long, path: String) {
        val p = RemotePath.clean(path)
        val parent = need(RemotePath.parent(p))
        val existing = resolve(p)
        // Återupptagbar uppladdning: först metadata, sedan själva filen i en ström
        val start = if (existing != null) {
            call {
                it.url("$base/upload/drive/v3/files/${existing.first}?uploadType=resumable&fields=id")
                    .patch("{}".toRequestBody(JSON_TYPE)).header("X-Upload-Content-Length", size.toString())
            }
        } else {
            val meta = JSONObject().put("name", RemotePath.name(p)).put("parents", JSONArray().put(parent.first))
            call {
                it.url("$base/upload/drive/v3/files?uploadType=resumable&fields=id")
                    .post(meta.toString().toRequestBody(JSON_TYPE)).header("X-Upload-Content-Length", size.toString())
            }
        }
        val location = start.use { it.header("Location") } ?: throw IOException("Google Drive gav ingen uppladdningsadress")
        val body = object : RequestBody() {
            override fun contentType() = OCTET
            override fun contentLength() = size
            override fun writeTo(sink: BufferedSink) { input.source().use { sink.writeAll(it) } }
        }
        val id = json { it.url(location).put(body) }.getString("id")
        ids[p] = id to false
    }

    override fun mkdir(path: String) {
        val p = RemotePath.clean(path)
        if (resolve(p) != null) return
        val parent = need(RemotePath.parent(p))
        val meta = JSONObject().put("name", RemotePath.name(p)).put("mimeType", FOLDER).put("parents", JSONArray().put(parent.first))
        val id = json { it.url("$base/drive/v3/files?fields=id").post(meta.toString().toRequestBody(JSON_TYPE)) }.getString("id")
        ids[p] = id to true
    }

    /** Lägger i Drives papperskorg (går att ångra i Drive i 30 dagar). */
    override fun delete(path: String, isDir: Boolean) {
        val p = RemotePath.clean(path)
        val (id, _) = need(p)
        call { it.url("$base/drive/v3/files/$id?fields=id").patch("""{"trashed":true}""".toRequestBody(JSON_TYPE)) }.close()
        ids.keys.removeAll { it == p || it.startsWith("$p/") }
    }

    override fun close() {}

    companion object {
        const val FOLDER = "application/vnd.google-apps.folder"
        private val JSON_TYPE = "application/json; charset=UTF-8".toMediaType()
        private val OCTET = "application/octet-stream".toMediaType()

        fun parseTime(s: String): Long {
            if (s.isEmpty()) return 0
            return runCatching {
                SimpleDateFormat("yyyy-MM-dd'T'HH:mm:ss.SSS'Z'", Locale.ROOT).apply { timeZone = TimeZone.getTimeZone("UTC") }.parse(s)!!.time
            }.getOrElse {
                runCatching {
                    SimpleDateFormat("yyyy-MM-dd'T'HH:mm:ss'Z'", Locale.ROOT).apply { timeZone = TimeZone.getTimeZone("UTC") }.parse(s)!!.time
                }.getOrDefault(0)
            }
        }
    }
}
