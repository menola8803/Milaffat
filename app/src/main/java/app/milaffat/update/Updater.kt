package app.milaffat.update

import android.content.Context
import android.content.Intent
import android.net.Uri
import android.os.Build
import android.provider.Settings as AndroidSettings
import androidx.core.content.FileProvider
import app.milaffat.BuildConfig
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.withContext
import org.json.JSONObject
import java.io.File
import java.net.HttpURLConnection
import java.net.URL

data class Release(val version: String, val apkUrl: String, val notes: String)

/** Söker efter nya versioner under GitHub Releases och installerar Milaffat.apk. */
object Updater {
    const val REPO = "menola8803/Milaffat"
    private const val API = "https://api.github.com/repos/$REPO/releases/latest"
    /** Kan bytas i tester för att låtsas att API:et inte svarar. */
    internal var apiUrl = API

    /** Jämför versioner som "1.0.12" och "v1.2". Positivt om [a] är nyare än [b]. */
    fun compareVersions(a: String, b: String): Int {
        fun parts(v: String) = v.trim().removePrefix("v").substringBefore('-')
            .split('.').map { it.toIntOrNull() ?: 0 }
        val pa = parts(a)
        val pb = parts(b)
        for (i in 0 until maxOf(pa.size, pb.size)) {
            val d = (pa.getOrElse(i) { 0 }).compareTo(pb.getOrElse(i) { 0 })
            if (d != 0) return d
        }
        return 0
    }

    fun isNewer(remote: String, installed: String = BuildConfig.VERSION_NAME) = compareVersions(remote, installed) > 0

    private const val WEB_LATEST = "https://github.com/$REPO/releases/latest"
    private const val WEB_APK = "https://github.com/$REPO/releases/latest/download/Milaffat.apk"

    /**
     * Läser senaste releasen. Först via GitHubs API; om det inte går (t.ex. när mobiloperatören
     * delar IP-adress med många och API:ets gräns på 60 frågor i timmen är nådd) via vanliga
     * webbsidan, som skickar vidare till den senaste versionens sida.
     */
    suspend fun latest(): Release = withContext(Dispatchers.IO) {
        // Samma väg som en webbläsare (github.com) först, API:et sist. Alla fel, även DNS, provar nästa väg.
        val errors = ArrayList<String>()
        for (way in listOf<() -> Release>({ latestFromWeb(WEB_LATEST) }, { latestFromWeb(WEB_APK) }, { latestFromApi() })) {
            try {
                return@withContext way()
            } catch (e: Exception) {
                errors.add(e.message ?: e.javaClass.simpleName)
            }
        }
        throw java.io.IOException(errors.first())
    }

    /**
     * Läser versionen ur GitHubs omdirigering, utan API och utan frågegräns:
     * /releases/latest → /releases/tag/vX, eller /releases/latest/download/Milaffat.apk → /releases/download/vX/Milaffat.apk.
     */
    internal fun latestFromWeb(url: String = WEB_LATEST): Release {
        val conn = (URL(url).openConnection() as HttpURLConnection).apply {
            instanceFollowRedirects = false
            connectTimeout = 10_000
            readTimeout = 15_000
            requestMethod = "HEAD"
            setRequestProperty("User-Agent", "Milaffat")
        }
        try {
            val loc = conn.getHeaderField("Location") ?: throw java.io.IOException("HTTP ${conn.responseCode}")
            val tag = tagFromLocation(loc) ?: throw java.io.IOException("Okänd adress: $loc")
            return Release(tag.removePrefix("v"), "https://github.com/$REPO/releases/download/$tag/Milaffat.apk", "")
        } finally {
            conn.disconnect()
        }
    }

    fun tagFromLocation(loc: String): String? {
        val rest = when {
            "/releases/tag/" in loc -> loc.substringAfter("/releases/tag/")
            "/releases/download/" in loc -> loc.substringAfter("/releases/download/")
            else -> return null
        }
        return rest.substringBefore('?').substringBefore('/').ifEmpty { null }
    }

    private fun latestFromApi(): Release {
        val conn = (URL(apiUrl).openConnection() as HttpURLConnection).apply {
            connectTimeout = 10_000
            readTimeout = 15_000
            setRequestProperty("Accept", "application/vnd.github+json")
            setRequestProperty("User-Agent", "Milaffat")
        }
        return try {
            if (conn.responseCode != 200) throw java.io.IOException("HTTP ${conn.responseCode}")
            val json = JSONObject(conn.inputStream.bufferedReader().readText())
            val assets = json.getJSONArray("assets")
            var url: String? = null
            for (i in 0 until assets.length()) {
                val a = assets.getJSONObject(i)
                if (a.getString("name") == "Milaffat.apk") url = a.getString("browser_download_url")
            }
            if (url == null) {
                for (i in 0 until assets.length()) {
                    val a = assets.getJSONObject(i)
                    if (a.getString("name").endsWith(".apk")) url = a.getString("browser_download_url")
                }
            }
            Release(
                version = json.getString("tag_name").removePrefix("v"),
                apkUrl = url ?: throw java.io.IOException("Ingen APK i releasen"),
                notes = json.optString("body", ""),
            )
        } finally {
            conn.disconnect()
        }
    }

    suspend fun download(context: Context, release: Release, onProgress: (Int) -> Unit): File = withContext(Dispatchers.IO) {
        val dir = File(context.cacheDir, "update").apply { mkdirs() }
        val out = File(dir, "Milaffat.apk")
        var conn = URL(release.apkUrl).openConnection() as HttpURLConnection
        conn.instanceFollowRedirects = true
        conn.setRequestProperty("User-Agent", "Milaffat")
        // Följ omdirigeringar manuellt (GitHub skickar vidare till en annan värd)
        var hops = 0
        while (conn.responseCode in 300..399 && hops < 5) {
            val next = conn.getHeaderField("Location") ?: break
            conn.disconnect()
            conn = URL(next).openConnection() as HttpURLConnection
            conn.setRequestProperty("User-Agent", "Milaffat")
            hops++
        }
        try {
            if (conn.responseCode != 200) throw java.io.IOException("HTTP ${conn.responseCode}")
            val total = conn.contentLengthLong
            var done = 0L
            conn.inputStream.use { input ->
                out.outputStream().use { output ->
                    val buf = ByteArray(128 * 1024)
                    while (true) {
                        currentCoroutineContext().ensureActive()
                        val n = input.read(buf)
                        if (n < 0) break
                        output.write(buf, 0, n)
                        done += n
                        if (total > 0) onProgress((done * 100 / total).toInt())
                    }
                }
            }
            out
        } finally {
            conn.disconnect()
        }
    }

    fun canInstall(context: Context): Boolean =
        Build.VERSION.SDK_INT < Build.VERSION_CODES.O || context.packageManager.canRequestPackageInstalls()

    fun openInstallPermission(context: Context) {
        context.startActivity(
            Intent(AndroidSettings.ACTION_MANAGE_UNKNOWN_APP_SOURCES, Uri.parse("package:" + context.packageName))
                .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
        )
    }

    fun install(context: Context, apk: File) {
        val uri = FileProvider.getUriForFile(context, context.packageName + ".files", apk)
        context.startActivity(
            Intent(Intent.ACTION_VIEW)
                .setDataAndType(uri, "application/vnd.android.package-archive")
                .addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION or Intent.FLAG_ACTIVITY_NEW_TASK)
        )
    }
}
