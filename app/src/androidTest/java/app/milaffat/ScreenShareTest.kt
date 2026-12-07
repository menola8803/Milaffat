package app.milaffat

import android.content.Context
import android.graphics.BitmapFactory
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.performClick
import androidx.test.core.app.ApplicationProvider
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import androidx.test.uiautomator.By
import androidx.test.uiautomator.UiDevice
import androidx.test.uiautomator.Until
import app.milaffat.TestSupport.waitForText
import app.milaffat.tv.DirectTv
import app.milaffat.tv.ScreenShare
import app.milaffat.tv.ScreenShareService
import app.milaffat.ui.theme.MilaffatTheme
import app.milaffat.ui.tv.DirectTvScreen
import app.milaffat.ui.tv.ScreenShareScreen
import org.junit.After
import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import java.net.HttpURLConnection
import java.net.URL
import java.util.regex.Pattern

@RunWith(AndroidJUnit4::class)
class ScreenShareTest {
    @get:Rule val rule = createComposeRule()
    private val ctx: Context get() = ApplicationProvider.getApplicationContext()

    @After fun teardown() {
        ScreenShareService.stop(ctx)
        ScreenShare.stopAll()
        DirectTv.stop()
    }

    private fun get(path: String): Pair<Int, ByteArray> {
        val c = URL("http://127.0.0.1:${ScreenShare.port}$path").openConnection() as HttpURLConnection
        c.readTimeout = 5000
        val code = c.responseCode
        val body = if (code == 200) c.inputStream.use { it.readBytes() } else ByteArray(0)
        c.disconnect()
        return code to body
    }

    @Test fun serverHandsOutFrames() {
        ScreenShare.startServer()
        ScreenShare.markStarted()
        assertEquals(204, get("/skarm.jpg").first)
        val frame = byteArrayOf(0xFF.toByte(), 0xD8.toByte(), 1, 2, 3, 0xFF.toByte(), 0xD9.toByte())
        ScreenShare.publishFrame(frame)
        val page = String(get("/skarm").second)
        assertTrue(page.contains("/skarm.jpg"))
        assertArrayEquals(frame, get("/skarm.jpg").second)

        // MJPEG-strömmen börjar med en hel bild
        val c = URL("http://127.0.0.1:${ScreenShare.port}/skarm.mjpg").openConnection() as HttpURLConnection
        c.readTimeout = 5000
        assertTrue(c.contentType.startsWith("multipart/x-mixed-replace"))
        val prefix = "--milaffat\r\nContent-Type: image/jpeg\r\nContent-Length: 7\r\n\r\n"
        val head = ByteArray(200)
        var n = 0
        c.inputStream.use { s ->
            // Läs bara första bilden: strömmen väntar sedan på nästa
            while (n < prefix.length + frame.size) {
                val r = s.read(head, n, head.size - n)
                if (r < 0) break
                n += r
            }
        }
        val text = String(head, 0, n, Charsets.ISO_8859_1)
        assertTrue(text, text.startsWith(prefix))
        assertArrayEquals(frame, head.copyOfRange(prefix.length, prefix.length + frame.size))

        // Paus: nya bilder tas inte emot
        ScreenShare.setPaused(true)
        ScreenShare.publishFrame(byteArrayOf(9, 9))
        assertArrayEquals(frame, get("/skarm.jpg").second)
    }

    @Test fun sharesRealScreen() {
        // Tillåt skärmfångst utan dialog om systemet går med på det, annars trycker vi på Starta
        TestSupport.shell("appops set ${ctx.packageName} PROJECT_MEDIA allow")
        ScreenShare.setPaused(false)
        rule.setContent { MilaffatTheme(dark = false) { ScreenShareScreen {} } }
        rule.waitForText(ctx.getString(R.string.share_start).uppercase(), timeout = 10_000)
        TestSupport.shot(rule, "32-dela-skarm-redo")
        rule.onNodeWithTag("share_main").performClick()

        val device = UiDevice.getInstance(InstrumentationRegistry.getInstrumentation())
        val end = System.currentTimeMillis() + 20_000
        while (!ScreenShare.state.value.running && System.currentTimeMillis() < end) {
            // Välj "Hela skärmen" om systemet frågar, och tryck sedan Starta
            device.findObject(By.text(Pattern.compile("(?i)(entire screen|share entire screen|hela skärmen)")))?.click()
            device.findObject(By.text(Pattern.compile("(?i)(start now|start|starta nu|starta|next|nästa)")).clickable(true))?.click()
                ?: device.findObject(By.text(Pattern.compile("(?i)(start now|start|starta nu|starta)")))?.click()
            device.wait(Until.hasObject(By.pkg(ctx.packageName)), 1000)
        }
        assertTrue("delningen startade inte", ScreenShare.state.value.running)
        ScreenShare.setPaused(false)
        val end2 = System.currentTimeMillis() + 25_000
        var nudged = 0L
        while (ScreenShare.latestFrame() == null && System.currentTimeMillis() < end2) {
            // En stilla skärm ger inga nya bilder: rör lite på skärmen
            if (System.currentTimeMillis() - nudged > 3000) {
                device.openNotification(); Thread.sleep(400); device.pressBack()
                nudged = System.currentTimeMillis()
            }
            Thread.sleep(200)
        }
        val jpeg = ScreenShare.latestFrame()
        assertNotNull("ingen bild från skärmen", jpeg)
        val bmp = BitmapFactory.decodeByteArray(jpeg, 0, jpeg!!.size)
        assertEquals("720p: kortsidan", 720, minOf(bmp.width, bmp.height))
        val served = get("/skarm.jpg").second
        assertNotNull("TV:n får en bild", BitmapFactory.decodeByteArray(served, 0, served.size))
        Thread.sleep(1500)
        rule.waitForText(ctx.getString(R.string.share_live).uppercase(), timeout = 5_000)
        TestSupport.shot(rule, "33-dela-skarm-live")
    }

    @Test fun directTvScreenStartsOrExplains() {
        TestSupport.shell("pm grant ${ctx.packageName} android.permission.NEARBY_WIFI_DEVICES")
        rule.setContent { MilaffatTheme(dark = false) { DirectTvScreen(onBack = {}, onPickFile = {}) } }
        rule.waitForText(ctx.getString(R.string.direct_local), timeout = 10_000)
        rule.onNodeWithTag("direct_main").performClick()
        // Emulatorn kan sakna eget nät: då ska ett begripligt fel visas, annars nätverksnamnet
        rule.waitUntil(15_000) {
            val s = DirectTv.state.value
            (s.running && s.ssid != null) || s.error != null
        }
        Thread.sleep(500)
        TestSupport.shot(rule, "34-direkt-till-tv")
        val s = DirectTv.state.value
        if (s.running) rule.onNodeWithTag("direct_ssid").assertExists()
        else rule.onNodeWithTag("direct_error").assertExists()
    }
}
