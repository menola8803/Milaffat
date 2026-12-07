package app.milaffat

import android.content.Context
import androidx.test.core.app.ApplicationProvider
import androidx.test.ext.junit.runners.AndroidJUnit4
import app.milaffat.data.Settings
import app.milaffat.wifi.WifiServer
import org.json.JSONArray
import org.json.JSONObject
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import java.io.File
import java.net.HttpURLConnection
import java.net.URL
import java.net.URLEncoder

/** Startar WiFi-servern och provar den som en webbläsare skulle göra. */
@RunWith(AndroidJUnit4::class)
class WifiServerTest {
    private val ctx: Context get() = ApplicationProvider.getApplicationContext()
    private val port = 8089
    private lateinit var dir: File

    @Before fun start() {
        TestSupport.grantPermissions()
        dir = File(TestSupport.root.parentFile, "MilaffatWifiTest").apply { deleteRecursively(); mkdirs() }
        File(dir, "hej.txt").writeText("hej från telefonen")
        Settings.update { it.copy(wifiPort = port, wifiReadOnly = false) }
        WifiServer.start(ctx)
        assertTrue(WifiServer.state.value.running)
    }

    @After fun stop() {
        WifiServer.stop()
        Settings.update { it.copy(wifiPort = 8080, wifiReadOnly = false) }
        dir.deleteRecursively()
        Thread.sleep(500)
    }

    private fun http(method: String, path: String, token: String? = null, body: ByteArray? = null): Pair<Int, ByteArray> {
        val c = URL("http://127.0.0.1:$port$path").openConnection() as HttpURLConnection
        c.requestMethod = method
        token?.let { c.setRequestProperty("X-Token", it) }
        if (body != null) {
            c.doOutput = true
            c.outputStream.use { it.write(body) }
        }
        val code = c.responseCode
        val bytes = (if (code < 400) c.inputStream else c.errorStream)?.use { it.readBytes() } ?: ByteArray(0)
        c.disconnect()
        return code to bytes
    }

    private fun enc(s: String) = URLEncoder.encode(s, "UTF-8")

    @Test fun loginListUploadDownloadDelete() {
        // Webbsidan
        val (pageCode, page) = http("GET", "/")
        assertEquals(200, pageCode)
        assertTrue(page.decodeToString().contains("Milaffat"))

        // Utan PIN: nekas
        assertEquals(401, http("GET", "/api/roots").first)
        assertEquals(401, http("POST", "/api/login?pin=0000x").first)

        val (code, login) = http("POST", "/api/login?pin=" + WifiServer.state.value.pin)
        assertEquals(200, code)
        val token = JSONObject(login.decodeToString()).getString("token")

        val roots = JSONArray(http("GET", "/api/roots", token).second.decodeToString())
        assertTrue(roots.length() >= 1)

        val list = http("GET", "/api/list?path=" + enc(dir.path), token).second.decodeToString()
        assertTrue(list.contains("hej.txt"))

        // Utanför lagringen: nekas
        assertEquals(403, http("GET", "/api/list?path=" + enc("/data/data"), token).first)

        // Ladda upp och ner
        val up = http("PUT", "/api/upload?path=" + enc(dir.path) + "&name=upp.txt", token, "från datorn".toByteArray())
        assertEquals(200, up.first)
        assertEquals("från datorn", File(dir, "upp.txt").readText())
        val down = http("GET", "/api/file?path=" + enc(File(dir, "hej.txt").path), token)
        assertEquals(200, down.first)
        assertEquals("hej från telefonen", down.second.decodeToString())

        // Ny mapp och ta bort
        assertEquals(200, http("POST", "/api/mkdir?path=" + enc(dir.path) + "&name=Ny", token).first)
        assertTrue(File(dir, "Ny").isDirectory)
        assertEquals(200, http("DELETE", "/api/file?path=" + enc(File(dir, "upp.txt").path), token).first)
        assertFalse(File(dir, "upp.txt").exists())

        // Endast läsning
        Settings.update { it.copy(wifiReadOnly = true) }
        assertEquals(403, http("PUT", "/api/upload?path=" + enc(dir.path) + "&name=nej.txt", token, "x".toByteArray()).first)
        assertEquals(403, http("DELETE", "/api/file?path=" + enc(File(dir, "hej.txt").path), token).first)
        assertTrue(File(dir, "hej.txt").exists())
    }
}
