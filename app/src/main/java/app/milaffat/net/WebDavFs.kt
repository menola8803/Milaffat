package app.milaffat.net

import okhttp3.Credentials
import okhttp3.HttpUrl
import okhttp3.HttpUrl.Companion.toHttpUrl
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.RequestBody
import okhttp3.RequestBody.Companion.toRequestBody
import okhttp3.Response
import okio.BufferedSink
import okio.source
import org.w3c.dom.Element
import java.io.IOException
import java.io.InputStream
import java.io.OutputStream
import java.net.URLDecoder
import java.util.concurrent.TimeUnit
import javax.xml.parsers.DocumentBuilderFactory

/** WebDAV (Nextcloud, ownCloud, NAS m.fl.). */
class WebDavFs(conn: RemoteConn) : RemoteFs {
    private val client = OkHttpClient.Builder()
        .connectTimeout(15, TimeUnit.SECONDS)
        .readTimeout(60, TimeUnit.SECONDS)
        .writeTimeout(60, TimeUnit.SECONDS)
        .build()
    private val auth = if (conn.user.isEmpty()) null else Credentials.basic(conn.user, conn.password, Charsets.UTF_8)
    private val scheme = if (conn.proto == Proto.WEBDAVS) "https" else "http"
    private val host = conn.host
    private val port = conn.port
    private val baseSegments = RemotePath.clean(conn.path).split('/').filter { it.isNotEmpty() }

    init {
        // Kontrollera inloggningen direkt
        list("")
    }

    private fun url(path: String, dir: Boolean = false): HttpUrl {
        val segs = baseSegments + RemotePath.clean(path).split('/').filter { it.isNotEmpty() }
        val b = HttpUrl.Builder().scheme(scheme).host(host).port(port)
        segs.forEach { b.addPathSegment(it) }
        if (dir && segs.isNotEmpty()) b.addPathSegment("")
        return b.build()
    }

    private fun req(url: HttpUrl) = Request.Builder().url(url).apply { auth?.let { header("Authorization", it) } }

    private fun Response.ensure(): Response {
        if (!isSuccessful) {
            close()
            throw when (code) {
                401, 403 -> RemoteException("Fel användarnamn eller lösenord ($code)")
                404 -> RemoteException("Hittades inte (404)")
                else -> IOException("Servern svarade $code $message")
            }
        }
        return this
    }

    override fun list(path: String): List<RemoteEntry> {
        val body = PROPFIND_BODY.toRequestBody(XML)
        val r = client.newCall(req(url(path, dir = true)).method("PROPFIND", body).header("Depth", "1").build()).execute().ensure()
        val xml = r.use { it.body?.string().orEmpty() }
        return parseMultistatus(xml, url(path, dir = true).encodedPath).map {
            it.copy(path = RemotePath.join(path, it.name))
        }
    }

    override fun download(path: String, out: OutputStream) {
        client.newCall(req(url(path)).get().build()).execute().ensure().use { r ->
            r.body?.byteStream()?.use { it.copyTo(out, 256 * 1024) }
        }
    }

    override fun upload(input: InputStream, size: Long, path: String) {
        val body = object : RequestBody() {
            override fun contentType() = OCTET
            override fun contentLength() = size
            override fun writeTo(sink: BufferedSink) { sink.writeAll(input.source()) }
        }
        client.newCall(req(url(path)).put(body).build()).execute().ensure().close()
    }

    override fun mkdir(path: String) {
        client.newCall(req(url(path, dir = true)).method("MKCOL", null).build()).execute().ensure().close()
    }

    override fun delete(path: String, isDir: Boolean) {
        client.newCall(req(url(path, dir = isDir)).delete().build()).execute().ensure().close()
    }

    override fun close() {
        client.dispatcher.executorService.shutdown()
        client.connectionPool.evictAll()
    }

    companion object {
        private val XML = "application/xml; charset=utf-8".toMediaType()
        private val OCTET = "application/octet-stream".toMediaType()
        private const val DAV = "DAV:"
        private const val PROPFIND_BODY = """<?xml version="1.0" encoding="utf-8"?>
<d:propfind xmlns:d="DAV:"><d:prop><d:resourcetype/><d:getcontentlength/><d:getlastmodified/></d:prop></d:propfind>"""

        /** Läser svaret på PROPFIND. Själva mappen ([selfPath]) tas bort ur listan. */
        fun parseMultistatus(xml: String, selfPath: String): List<RemoteEntry> {
            // Inga DOCTYPE: skyddar mot XML-entiteter (Androids tolk har inte den inställningen)
            if (xml.contains("<!DOCTYPE", ignoreCase = true)) throw IOException("Ogiltigt svar från servern")
            val f = DocumentBuilderFactory.newInstance().apply {
                isNamespaceAware = true
                runCatching { setFeature("http://apache.org/xml/features/disallow-doctype-decl", true) }
                isExpandEntityReferences = false
            }
            val doc = f.newDocumentBuilder().parse(xml.byteInputStream())
            val self = decode(selfPath).trimEnd('/')
            val out = mutableListOf<RemoteEntry>()
            val responses = doc.getElementsByTagNameNS(DAV, "response")
            for (i in 0 until responses.length) {
                val r = responses.item(i) as Element
                val href = r.first("href")?.textContent?.trim() ?: continue
                val hrefPath = decode(
                    runCatching { href.toHttpUrl().encodedPath }.getOrDefault(href.substringBefore('?')),
                ).trimEnd('/')
                if (hrefPath == self || hrefPath.isEmpty()) continue
                val name = hrefPath.substringAfterLast('/')
                if (name.isEmpty()) continue
                var dir = false
                var size = 0L
                var modified = 0L
                val propstats = r.getElementsByTagNameNS(DAV, "propstat")
                for (j in 0 until propstats.length) {
                    val ps = propstats.item(j) as Element
                    val status = ps.first("status")?.textContent.orEmpty()
                    if (status.isNotEmpty() && " 200 " !in "$status ") continue
                    val prop = ps.first("prop") ?: continue
                    prop.first("resourcetype")?.let { if (it.first("collection") != null) dir = true }
                    prop.first("getcontentlength")?.textContent?.trim()?.toLongOrNull()?.let { size = it }
                    prop.first("getlastmodified")?.textContent?.trim()?.let { modified = parseDate(it) }
                }
                out += RemoteEntry(name, name, dir, if (dir) 0 else size, modified)
            }
            return out
        }

        private fun Element.first(local: String): Element? =
            getElementsByTagNameNS(DAV, local).let { if (it.length > 0) it.item(0) as Element else null }

        private fun decode(s: String): String = URLDecoder.decode(s.replace("+", "%2B"), "UTF-8")

        private fun parseDate(s: String): Long = runCatching {
            java.time.ZonedDateTime.parse(s, java.time.format.DateTimeFormatter.RFC_1123_DATE_TIME).toInstant().toEpochMilli()
        }.getOrDefault(0L)
    }
}
