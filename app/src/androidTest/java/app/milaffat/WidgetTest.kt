package app.milaffat

import android.content.Context
import android.content.Intent
import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Color
import android.view.View
import android.view.ViewGroup
import android.widget.FrameLayout
import android.widget.TextView
import androidx.compose.ui.test.hasTestTag
import androidx.compose.ui.test.junit4.createEmptyComposeRule
import androidx.test.core.app.ActivityScenario
import androidx.test.core.app.ApplicationProvider
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import app.milaffat.data.AppSettings
import app.milaffat.data.Settings
import app.milaffat.widget.WidgetOpen
import app.milaffat.widget.Widgets
import app.milaffat.wifi.WifiServer
import app.milaffat.wifi.WifiServerService
import org.junit.After
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import java.io.File

/** Widgetarna går att visa (som på hemskärmen) och knapparna öppnar rätt ställe i appen. */
@RunWith(AndroidJUnit4::class)
class WidgetTest {
    @get:Rule val rule = createEmptyComposeRule()
    private val ctx: Context get() = ApplicationProvider.getApplicationContext()

    @After fun teardown() {
        WifiServerService.stop(ctx)
        File(ctx.filesDir, "valv").deleteRecursively()
    }

    private fun texts(v: View): List<String> = when (v) {
        is TextView -> listOf(v.text.toString())
        is ViewGroup -> (0 until v.childCount).flatMap { texts(v.getChildAt(it)) }
        else -> emptyList()
    }

    /** Blåser upp widgeten precis som en hemskärm gör, och sparar en bild av den. */
    private fun render(views: android.widget.RemoteViews, w: Int, h: Int, name: String): View {
        var view: View? = null
        InstrumentationRegistry.getInstrumentation().runOnMainSync {
            val parent = FrameLayout(ctx)
            val v = views.apply(ctx, parent)
            v.measure(View.MeasureSpec.makeMeasureSpec(w, View.MeasureSpec.EXACTLY), View.MeasureSpec.makeMeasureSpec(h, View.MeasureSpec.EXACTLY))
            v.layout(0, 0, w, h)
            val bmp = Bitmap.createBitmap(w, h, Bitmap.Config.ARGB_8888)
            Canvas(bmp).apply { drawColor(Color.rgb(120, 136, 160)) }.also { v.draw(it) }
            TestSupport.shots.mkdirs()
            File(TestSupport.shots, "$name.jpg").outputStream().use { bmp.compress(Bitmap.CompressFormat.JPEG, 80, it) }
            view = v
        }
        return view!!
    }

    @Test fun widgetsInflateAndShowState() {
        TestSupport.grantPermissions()
        val d = ctx.resources.displayMetrics.density
        val fav = render(Widgets.favorites(ctx), (340 * d).toInt(), (180 * d).toInt(), "80-widget-favoriter")
        val t = texts(fav)
        assertTrue(t.toString(), t.contains(ctx.getString(R.string.vault_title)) && t.contains(ctx.getString(R.string.bk_src_camera)))

        val st = render(Widgets.storage(ctx), (180 * d).toInt(), (120 * d).toInt(), "81-widget-lagring")
        assertTrue(texts(st).toString(), texts(st).any { it.contains(ctx.getString(R.string.wg_free, "").trim()) })

        val off = render(Widgets.wifi(ctx), (180 * d).toInt(), (120 * d).toInt(), "82-widget-wifi-av")
        assertTrue(texts(off).contains(ctx.getString(R.string.wg_wifi_off)))

        WifiServerService.start(ctx)
        val end = System.currentTimeMillis() + 10_000
        while (!WifiServer.state.value.running && System.currentTimeMillis() < end) Thread.sleep(100)
        assertTrue("servern startade", WifiServer.state.value.running)
        val on = render(Widgets.wifi(ctx), (180 * d).toInt(), (120 * d).toInt(), "83-widget-wifi-pa")
        assertTrue(texts(on).toString(), texts(on).any { it.contains("PIN") && it.contains(":") })
    }

    @Test fun widgetOpensVault() {
        TestSupport.grantPermissions()
        File(ctx.filesDir, "valv").deleteRecursively()
        Settings.update { AppSettings(rememberLocation = false, backTwice = false) }
        val i = Intent(ctx, MainActivity::class.java).putExtra(WidgetOpen.EXTRA, WidgetOpen.VAULT)
        ActivityScenario.launch<MainActivity>(i).use {
            rule.waitUntil(20_000) { rule.onAllNodes(hasTestTag("vault_create")).fetchSemanticsNodes().isNotEmpty() }
        }
    }

    @Test fun widgetOpensFolder() {
        TestSupport.grantPermissions()
        Settings.update { AppSettings(rememberLocation = false, backTwice = false) }
        val dir = File(android.os.Environment.getExternalStorageDirectory(), "MilaffatWidget/inne").apply { mkdirs() }
        File(dir, "hittad.txt").writeText("x")
        try {
            val i = Intent(ctx, MainActivity::class.java).putExtra(WidgetOpen.EXTRA, WidgetOpen.path("/sdcard/MilaffatWidget"))
            ActivityScenario.launch<MainActivity>(i).use {
                rule.waitUntil(20_000) {
                    rule.onAllNodes(androidx.compose.ui.test.hasText("inne")).fetchSemanticsNodes().isNotEmpty()
                }
            }
        } finally {
            File(android.os.Environment.getExternalStorageDirectory(), "MilaffatWidget").deleteRecursively()
        }
    }
}
