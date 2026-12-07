package app.milaffat

import android.content.Context
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.performClick
import androidx.test.core.app.ApplicationProvider
import androidx.test.ext.junit.runners.AndroidJUnit4
import app.milaffat.TestSupport.waitForText
import app.milaffat.tv.Dlna
import app.milaffat.tv.DlnaTarget
import app.milaffat.tv.TvCenter
import app.milaffat.ui.theme.MilaffatTheme
import app.milaffat.ui.tv.TvScreen
import io.ktor.http.ContentType
import io.ktor.server.cio.CIO
import io.ktor.server.engine.embeddedServer
import io.ktor.server.request.header
import io.ktor.server.request.receiveText
import io.ktor.server.response.respondText
import io.ktor.server.routing.get
import io.ktor.server.routing.post
import io.ktor.server.routing.routing
import kotlinx.coroutines.runBlocking
import org.junit.After
import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import java.io.File
import java.net.DatagramPacket
import java.net.HttpURLConnection
import java.net.InetAddress
import java.net.MulticastSocket
import java.net.ServerSocket
import java.net.URL
import java.util.concurrent.CopyOnWriteArrayList

/** En låtsas-TV i telefonen: svarar på sökning, tar emot styrkommandon och hämtar filen som en riktig TV. */
class FakeRenderer {
    val port = ServerSocket(0).use { it.localPort }
    val location = "http://127.0.0.1:$port/desc.xml"
    val actions = CopyOnWriteArrayList<String>()
    @Volatile var uri: String? = null
    @Volatile private var running = true
    private var ssdp: MulticastSocket? = null

    private val server = embeddedServer(CIO, port = port, host = "0.0.0.0") {
        routing {
            get("/desc.xml") {
                call.respondText(
                    """<?xml version="1.0"?><root xmlns="urn:schemas-upnp-org:device-1-0"><device>
<deviceType>urn:schemas-upnp-org:device:MediaRenderer:1</deviceType><friendlyName>Fake TV</friendlyName>
<manufacturer>Milaffat</manufacturer><modelName>Test</modelName><serviceList>
<service><serviceType>urn:schemas-upnp-org:service:AVTransport:1</serviceType><controlURL>/ctl</controlURL></service>
</serviceList></device></root>""",
                    ContentType.Text.Xml,
                )
            }
            post("/ctl") {
                val action = call.request.header("SOAPACTION").orEmpty().substringAfter('#').trim('"')
                val body = call.receiveText()
                actions += action
                if (action == "SetAVTransportURI") {
                    uri = body.substringAfter("<CurrentURI>").substringBefore("</CurrentURI>").replace("&amp;", "&")
                }
                val out = when (action) {
                    "GetPositionInfo" -> "<RelTime>0:00:05</RelTime><TrackDuration>0:01:00</TrackDuration>"
                    "GetTransportInfo" -> "<CurrentTransportState>PLAYING</CurrentTransportState>"
                    else -> ""
                }
                call.respondText(
                    """<?xml version="1.0"?><s:Envelope xmlns:s="http://schemas.xmlsoap.org/soap/envelope/"><s:Body><u:${action}Response xmlns:u="urn:schemas-upnp-org:service:AVTransport:1">$out</u:${action}Response></s:Body></s:Envelope>""",
                    ContentType.Text.Xml,
                )
            }
        }
    }

    fun start() {
        server.start(wait = false)
        Thread {
            runCatching {
                MulticastSocket(1900).use { s ->
                    ssdp = s
                    s.joinGroup(InetAddress.getByName("239.255.255.250"))
                    val buf = ByteArray(2048)
                    while (running) {
                        val p = DatagramPacket(buf, buf.size)
                        s.receive(p)
                        val text = String(p.data, 0, p.length)
                        if (text.startsWith("M-SEARCH")) {
                            val reply = "HTTP/1.1 200 OK\r\nCACHE-CONTROL: max-age=1800\r\nLOCATION: $location\r\n" +
                                "ST: urn:schemas-upnp-org:device:MediaRenderer:1\r\nUSN: uuid:fake-tv\r\n\r\n"
                            val r = reply.toByteArray()
                            s.send(DatagramPacket(r, r.size, p.address, p.port))
                        }
                    }
                }
            }
        }.start()
    }

    fun stop() {
        running = false
        runCatching { ssdp?.close() }
        server.stop(100, 300)
    }
}

@RunWith(AndroidJUnit4::class)
class TvTest {
    @get:Rule val rule = createComposeRule()
    private val ctx: Context get() = ApplicationProvider.getApplicationContext()
    private lateinit var tv: FakeRenderer
    private lateinit var video: File

    @Before fun setup() {
        tv = FakeRenderer().also { it.start() }
        video = File(ctx.cacheDir, "film test.mp4")
        video.writeBytes(ByteArray(200_000) { (it % 199).toByte() })
        Thread.sleep(500)
    }

    @After fun teardown() {
        TvCenter.stop()
        tv.stop()
        video.delete()
    }

    @Test fun findsTvOnNetwork() {
        val found = Dlna.discover(4000)
        assertTrue("Fake TV ska hittas, hittade: $found", found.any { it.name == "Fake TV" && it.model == "Milaffat Test" })
    }

    @Test fun sendsFileAndTvCanFetchIt() {
        val dev = Dlna.describe(tv.location)
        TvCenter.send(ctx, DlnaTarget(dev), video)
        val end = System.currentTimeMillis() + 10_000
        while ("Play" !in tv.actions && System.currentTimeMillis() < end) Thread.sleep(100)
        assertTrue("TV:n fick: ${tv.actions}", tv.actions.containsAll(listOf("SetAVTransportURI", "Play")))
        val url = tv.uri!!
        assertTrue(url, url.endsWith("/film%20test.mp4"))

        // Hela filen
        val all = (URL(url).openConnection() as HttpURLConnection).run {
            assertEquals(200, responseCode)
            assertEquals("video/mp4", contentType.substringBefore(';'))
            inputStream.use { it.readBytes() }
        }
        assertArrayEquals(video.readBytes(), all)
        // Del av filen (spola)
        val part = (URL(url).openConnection() as HttpURLConnection).run {
            setRequestProperty("Range", "bytes=1000-1999")
            assertEquals(206, responseCode)
            inputStream.use { it.readBytes() }
        }
        assertArrayEquals(video.readBytes().copyOfRange(1000, 2000), part)
        // Fel nyckel ger 404
        val bad = url.replace(Regex("/m/[0-9a-f]+/"), "/m/000000/")
        assertEquals(404, (URL(bad).openConnection() as HttpURLConnection).responseCode)

        // Position läses från TV:n
        val end2 = System.currentTimeMillis() + 5_000
        while (TvCenter.state.value.duration == 0L && System.currentTimeMillis() < end2) Thread.sleep(100)
        assertEquals(60L, TvCenter.state.value.duration)
        assertEquals(5L, TvCenter.state.value.position)

        TvCenter.togglePause()
        TvCenter.seek(30)
        val end3 = System.currentTimeMillis() + 5_000
        while (!tv.actions.containsAll(listOf("Pause", "Seek")) && System.currentTimeMillis() < end3) Thread.sleep(100)
        assertTrue("TV:n fick: ${tv.actions}", tv.actions.containsAll(listOf("Pause", "Seek")))
    }

    @Test fun tvScreenShowsDeviceAndPlays() {
        rule.setContent { MilaffatTheme(dark = false) { TvScreen(video.absolutePath) {} } }
        runBlocking { TvCenter.addByLocation(tv.location) }
        rule.waitForText("Fake TV", timeout = 10_000)
        TestSupport.shot(rule, "30-tv-enheter")
        rule.onNodeWithTag("tv_choose_Fake TV").performClick()
        rule.waitUntil(10_000) { "Play" in tv.actions }
        rule.waitForText(ctx.getString(R.string.tv_playing_on, "Fake TV").uppercase(), timeout = 10_000)
        rule.waitUntil(5_000) { TvCenter.state.value.duration > 0 }
        TestSupport.shot(rule, "31-tv-spelar")
    }
}
