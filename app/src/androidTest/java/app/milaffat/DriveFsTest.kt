package app.milaffat

import androidx.test.ext.junit.runners.AndroidJUnit4
import app.milaffat.net.DriveFs
import okhttp3.mockwebserver.Dispatcher
import okhttp3.mockwebserver.MockResponse
import okhttp3.mockwebserver.MockWebServer
import okhttp3.mockwebserver.RecordedRequest
import org.json.JSONArray
import org.json.JSONObject
import org.junit.After
import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import java.io.ByteArrayOutputStream
import java.net.URLDecoder

/**
 * Google Drive-koden mot en låtsas-Drive som svarar som Googles Drive API v3.
 * Själva inloggningen hos Google kan inte testas här (emulatorn har inget Google-konto).
 */
@RunWith(AndroidJUnit4::class)
class DriveFsTest {
    private class Item(val id: String, var name: String, val parent: String, val mime: String, var data: ByteArray = ByteArray(0), var trashed: Boolean = false)

    private val server = MockWebServer()
    private val items = LinkedHashMap<String, Item>()
    private val pending = HashMap<String, Pair<String, String>>() // session → (namn, förälder) eller ("", befintligt id)
    private var next = 1
    private var expiredOnce = true
    val seenTokens = ArrayList<String>()

    private fun json(o: Any, code: Int = 200) = MockResponse().setResponseCode(code).setHeader("Content-Type", "application/json").setBody(o.toString())

    @Before fun setup() {
        server.dispatcher = object : Dispatcher() {
            override fun dispatch(r: RecordedRequest): MockResponse = synchronized(items) {
                val token = r.getHeader("Authorization")?.removePrefix("Bearer ") ?: return json(JSONObject(), 401)
                seenTokens.add(token)
                if (token == "gammal") return json(JSONObject().put("error", JSONObject().put("message", "Invalid Credentials")), 401)
                val url = r.requestUrl!!
                val path = url.encodedPath
                val base = server.url("/").toString().trimEnd('/')
                when {
                    r.method == "GET" && path == "/drive/v3/files" -> {
                        val q = url.queryParameter("q")!!
                        val parent = Regex("'(.*)' in parents").find(q)!!.groupValues[1]
                        val a = JSONArray()
                        items.values.filter { it.parent == parent && !it.trashed }.forEach {
                            val o = JSONObject().put("id", it.id).put("name", it.name).put("mimeType", it.mime).put("modifiedTime", "2026-12-08T07:00:00.000Z")
                            if (it.mime != DriveFs.FOLDER) o.put("size", it.data.size.toString())
                            a.put(o)
                        }
                        json(JSONObject().put("files", a))
                    }
                    r.method == "GET" && path.startsWith("/drive/v3/files/") && url.queryParameter("alt") == "media" -> {
                        val it = items[path.removePrefix("/drive/v3/files/")] ?: return json(JSONObject(), 404)
                        MockResponse().setBody(okio.Buffer().write(it.data))
                    }
                    r.method == "POST" && path == "/drive/v3/files" -> {
                        val o = JSONObject(r.body.readUtf8())
                        val id = "id${next++}"
                        items[id] = Item(id, o.getString("name"), o.getJSONArray("parents").getString(0), o.getString("mimeType"))
                        json(JSONObject().put("id", id))
                    }
                    r.method == "POST" && path == "/upload/drive/v3/files" -> {
                        val o = JSONObject(r.body.readUtf8())
                        val s = "s${next++}"
                        pending[s] = o.getString("name") to o.getJSONArray("parents").getString(0)
                        MockResponse().setHeader("Location", "$base/upload/session/$s")
                    }
                    r.method == "PATCH" && path.startsWith("/upload/drive/v3/files/") -> {
                        val s = "s${next++}"
                        pending[s] = "" to path.removePrefix("/upload/drive/v3/files/")
                        MockResponse().setHeader("Location", "$base/upload/session/$s")
                    }
                    r.method == "PUT" && path.startsWith("/upload/session/") -> {
                        val (name, p) = pending.remove(path.removePrefix("/upload/session/"))!!
                        val bytes = r.body.readByteArray()
                        val id = if (name.isEmpty()) p.also { items[it]!!.data = bytes } else "id${next++}".also { items[it] = Item(it, name, p, "application/octet-stream", bytes) }
                        json(JSONObject().put("id", id))
                    }
                    r.method == "PATCH" && path.startsWith("/drive/v3/files/") -> {
                        val o = JSONObject(r.body.readUtf8())
                        items[path.removePrefix("/drive/v3/files/")]!!.trashed = o.optBoolean("trashed")
                        json(JSONObject().put("id", "x"))
                    }
                    else -> json(JSONObject().put("error", JSONObject().put("message", "okänt: ${r.method} $path")), 400)
                }
            }
        }
        server.start()
        items["f0"] = Item("f0", "Foton", "root", DriveFs.FOLDER)
        items["d1"] = Item("d1", "semester.jpg", "f0", "image/jpeg", ByteArray(300_000) { (it % 251).toByte() })
        items["d2"] = Item("d2", "kvitto's.pdf", "root", "application/pdf", "PDF".toByteArray())
    }

    @After fun teardown() = server.shutdown()

    private fun fs(tokens: Iterator<String> = generateSequence { "ny" }.iterator()) =
        DriveFs({ tokens.next() }, server.url("/").toString().trimEnd('/'))

    @Test fun listDownloadUploadMkdirDelete() {
        val fs = fs()
        val root = fs.list("")
        assertEquals(setOf("Foton", "kvitto's.pdf"), root.map { it.name }.toSet())
        assertTrue(root.first { it.name == "Foton" }.isDir)
        val photos = fs.list("Foton")
        assertEquals(300_000L, photos.single().size)
        assertTrue(photos.single().modified > 0)

        val out = ByteArrayOutputStream()
        fs.download("Foton/semester.jpg", out)
        assertArrayEquals(items["d1"]!!.data, out.toByteArray())
        // Namn med apostrof måste fungera i Drive-frågan
        val o2 = ByteArrayOutputStream(); fs.download("kvitto's.pdf", o2)
        assertEquals("PDF", o2.toString())

        fs.mkdir("Foton/2026")
        fs.mkdir("Foton/2026") // finns redan: inget fel
        assertEquals(1, items.values.count { it.name == "2026" })
        val data = ByteArray(120_000) { (it % 7).toByte() }
        fs.upload(data.inputStream(), data.size.toLong(), "Foton/2026/strand.jpg")
        assertArrayEquals(data, items.values.single { it.name == "strand.jpg" }.data)

        // Samma namn igen ersätter filen i stället för att skapa en kopia
        fs.upload("ny".toByteArray().inputStream(), 2, "Foton/2026/strand.jpg")
        assertEquals(1, items.values.count { it.name == "strand.jpg" })
        assertEquals("ny", String(items.values.single { it.name == "strand.jpg" }.data))

        fs.delete("Foton/2026/strand.jpg", false)
        assertTrue(items.values.single { it.name == "strand.jpg" }.trashed)
        assertFalse(fs.list("Foton/2026").any { it.name == "strand.jpg" })
    }

    @Test fun expiredTokenIsRenewed() {
        val fs = fs(listOf("gammal", "ny", "ny", "ny").iterator())
        assertEquals(2, fs.list("").size)
        assertEquals(listOf("gammal", "ny"), seenTokens.take(2))
    }

    @Test fun missingPathGivesClearError() {
        val e = runCatching { fs().list("Finns/inte") }.exceptionOrNull()
        assertTrue(e?.message, e?.message?.contains("Finns inte") == true)
    }
}
