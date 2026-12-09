package app.milaffat

import android.graphics.Bitmap
import android.graphics.Color
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.asAndroidBitmap
import androidx.compose.ui.test.*
import androidx.test.ext.junit.runners.AndroidJUnit4
import app.milaffat.TestSupport.waitForText
import app.milaffat.data.AppSettings
import app.milaffat.data.ThemeMode
import app.milaffat.ui.viewer.ImageZoomProbe
import app.milaffat.ui.viewer.TextZoomProbe
import app.milaffat.ui.viewer.ZoomMath
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import java.io.File
import kotlin.math.abs

/** Nypzoom med två riktiga fingrar i bild, text och docx, och benvita PDF-sidor. */
@RunWith(AndroidJUnit4::class)
class ViewerZoomUiTest : UiTestBase("MilaffatZoom") {

    private fun image(f: File, color: Int) = f.outputStream().use { out ->
        Bitmap.createBitmap(800, 600, Bitmap.Config.ARGB_8888).apply {
            eraseColor(color)
            // ett rutmönster så att zoomen syns på skärmbilden
            for (x in 0 until 800 step 40) for (y in 0 until 600) setPixel(x, y, Color.WHITE)
        }.compress(Bitmap.CompressFormat.PNG, 100, out)
    }

    private fun files(d: File) {
        image(File(d, "a-bild.png"), Color.rgb(184, 137, 47))
        image(File(d, "b-bild.png"), Color.rgb(40, 90, 160))
        File(d, "anteckning.txt").writeText((1..80).joinToString("\n") { "Rad $it med lite text att läsa" })
        TestSupport.createFiles() // ger rapport.docx och dokument.pdf i MilaffatTest
        File(TestSupport.root, "rapport.docx").copyTo(File(d, "rapport.docx"))
        File(TestSupport.root, "dokument.pdf").copyTo(File(d, "dokument.pdf"))
        TestSupport.root.deleteRecursively()
    }

    @Test fun pinchZoomImageFollowsFingers() {
        start { files(it) }
        openFolder()
        tapFile("a-bild.png")
        rule.waitForText("1 / 2")
        waitTag("zoom_image")
        Thread.sleep(600)
        val node = visibleImage()
        val b = node.fetchSemanticsNode().boundsInRoot
        val center = Offset(b.width / 2f, b.height / 2f)
        val focus = center + Offset(90f, 140f)
        // Två fingrar dras isär runt focus: zoomen ska ske runt den punkten
        node.performTouchInput {
            pinch(focus - Offset(60f, 0f), focus - Offset(220f, 0f), focus + Offset(60f, 0f), focus + Offset(220f, 0f), durationMillis = 600)
        }
        rule.waitForIdle()
        val z = ImageZoomProbe.current!!
        assertTrue("zoomad: ${z.scale}", z.scale > 2.5f)
        // Punkten under fingrarna ligger kvar: offset = (focus - mitten) * (1 - scale)
        val expected = (focus - center) * (1f - z.scale)
        assertTrue("x ${z.offset.x} ~ ${expected.x}", abs(z.offset.x - expected.x) < 40f)
        assertTrue("y ${z.offset.y} ~ ${expected.y}", abs(z.offset.y - expected.y) < 40f)
        TestSupport.shot(rule, "70-bild-nypzoom")

        // Inzoomad: svep flyttar bilden men byter inte bild
        node.performTouchInput { swipeLeft() }
        rule.waitForIdle()
        assertEquals(0, ImageZoomProbe.page)
        val maxX = (z.scale - 1f) * b.width / 2f
        assertTrue("inom kanten", abs(z.offset.x) <= maxX + 1f)

        // Dubbeltryck zoomar ut, sedan går det att svepa till nästa bild
        node.performTouchInput { doubleClick(center) }
        rule.waitUntil(3_000) { !z.zoomed }
        node.performTouchInput { swipeLeft() }
        rule.waitUntil(5_000) { ImageZoomProbe.page == 1 }
        Thread.sleep(500)

        // Dubbeltryck zoomar in där man trycker
        val tap = center + Offset(-80f, 60f)
        visibleImage().performTouchInput { doubleClick(tap) }
        rule.waitUntil(3_000) { ImageZoomProbe.current?.zoomed == true }
        val z2 = ImageZoomProbe.current!!
        assertEquals(ZoomMath.DOUBLE_TAP, z2.scale)
        TestSupport.shot(rule, "71-bild-dubbeltryck")
    }

    /** Bilden som syns nu (sidan bredvid finns också, utanför skärmen). */
    private fun visibleImage(): SemanticsNodeInteraction {
        val all = rule.onAllNodesWithTag("zoom_image")
        val i = all.fetchSemanticsNodes().indexOfFirst { abs(it.boundsInRoot.left) < 5f }
        return all[i.coerceAtLeast(0)]
    }

    private fun pinchText() {
        waitTag("text_zoom")
        val before = TextZoomProbe.value
        rule.onAllNodesWithTag("text_zoom")[0].performTouchInput {
            pinch(center - Offset(50f, 0f), center - Offset(200f, 0f), center + Offset(50f, 0f), center + Offset(200f, 0f), durationMillis = 500)
        }
        rule.waitForIdle()
        assertTrue("textzoom ${TextZoomProbe.value}", TextZoomProbe.value > before * 1.5f)
    }

    @Test fun pinchZoomTextAndDocx() {
        start { files(it) }
        openFolder()
        tapFile("anteckning.txt")
        rule.waitForText("Rad 1 med", substring = true)
        pinchText()
        TestSupport.shot(rule, "72-text-nypzoom")
        back()
        tapFile("rapport.docx")
        rule.waitForText("Rubrik ett")
        pinchText()
        TestSupport.shot(rule, "73-docx-nypzoom")
        back()
    }

    private fun isBone(c: Int) =
        abs(Color.red(c) - 0xFA) <= 4 && abs(Color.green(c) - 0xF6) <= 4 && abs(Color.blue(c) - 0xEC) <= 4

    @Test fun pdfPagesAreBoneWhiteInDarkTheme() {
        start(AppSettings(rememberLocation = false, backTwice = false, themeMode = ThemeMode.DARK)) { files(it) }
        openFolder()
        tapFile("dokument.pdf")
        rule.waitForText(s(R.string.viewer_page, 1, 2))
        waitTag("pdf_page_0")
        Thread.sleep(1000)
        val bmp = rule.onNodeWithTag("pdf_page_0").captureToImage().asAndroidBitmap()
        val corner = bmp.getPixel(bmp.width - 6, bmp.height - 6)
        val mid = bmp.getPixel(bmp.width / 2, bmp.height * 3 / 4)
        assertTrue("hörn %08X".format(corner), isBone(corner))
        assertTrue("mitten %08X".format(mid), isBone(mid))
        TestSupport.shot(rule, "74-pdf-benvit-morkt-tema")
        back()
    }
}
