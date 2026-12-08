package app.milaffat

import android.content.Context
import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.LinearGradient
import android.graphics.Paint
import android.graphics.Shader
import android.os.Environment
import androidx.compose.ui.test.*
import androidx.compose.ui.test.junit4.createEmptyComposeRule
import androidx.test.core.app.ActivityScenario
import androidx.test.core.app.ApplicationProvider
import androidx.test.ext.junit.runners.AndroidJUnit4
import app.milaffat.TestSupport.waitForText
import app.milaffat.data.AppSettings
import app.milaffat.data.Settings
import app.milaffat.fs.DupMode
import app.milaffat.fs.Duplicates
import app.milaffat.fs.ImageHash
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import java.io.File

@RunWith(AndroidJUnit4::class)
class StorageUiTest {
    @get:Rule val rule = createEmptyComposeRule()
    private val ctx: Context get() = ApplicationProvider.getApplicationContext()
    private fun s(id: Int, vararg a: Any) = ctx.getString(id, *a)
    private val dir = File(Environment.getExternalStorageDirectory(), "MilaffatDup")

    private fun picture(f: File, w: Int, h: Int, tint: Int = 0) {
        val b = Bitmap.createBitmap(w, h, Bitmap.Config.ARGB_8888)
        val c = Canvas(b)
        val p = Paint().apply { shader = LinearGradient(0f, 0f, w.toFloat(), h.toFloat(), Color.rgb(20, 35, 58), Color.rgb(201, 163, 90 + tint), Shader.TileMode.CLAMP) }
        c.drawRect(0f, 0f, w.toFloat(), h.toFloat(), p)
        c.drawCircle(w * 0.3f, h * 0.4f, w * 0.15f, Paint().apply { color = Color.WHITE })
        f.outputStream().use { b.compress(Bitmap.CompressFormat.PNG, 100, it) }
    }

    @Before fun setup() {
        TestSupport.grantPermissions()
        dir.deleteRecursively()
        File(dir, "kopia").mkdirs()
        picture(File(dir, "foto.png"), 800, 600)
        File(dir, "foto.png").setLastModified(System.currentTimeMillis() - 86_400_000)
        File(dir, "foto.png").copyTo(File(dir, "kopia/foto.png"))
        // Samma motiv i mindre storlek: inte samma innehåll, men en liknande bild
        picture(File(dir, "liten.png"), 400, 300)
        // Helt annan bild
        val other = Bitmap.createBitmap(400, 300, Bitmap.Config.ARGB_8888).apply {
            for (x in 0 until 400) for (y in 0 until 300) setPixel(x, y, if ((x / 20 + y / 20) % 2 == 0) Color.BLACK else Color.WHITE)
        }
        File(dir, "rutor.png").outputStream().use { other.compress(Bitmap.CompressFormat.PNG, 100, it) }
    }

    @After fun cleanup() { dir.deleteRecursively() }

    @Test fun similarImagesAreFound() {
        val groups = Duplicates.find(listOf(dir), DupMode.SIMILAR_IMAGES, minSize = 1, imageHash = { ImageHash.dHash(it) })
        assertEquals(1, groups.size)
        val names = groups[0].files.map { it.name }.toSet()
        assertTrue(names.toString(), names.containsAll(listOf("foto.png", "liten.png")))
        assertFalse(names.contains("rutor.png"))
    }

    @Test fun storageMapAndDeleteDuplicate() {
        Settings.update { AppSettings(rememberLocation = false, backTwice = false) }
        val scenario = ActivityScenario.launch(MainActivity::class.java)
        try {
            rule.waitForText(s(R.string.active_panel), timeout = 15_000)
            rule.onNode(hasText(s(R.string.st_title)) and hasAnyAncestor(hasTestTag("toolbar"))).performScrollTo().performClick()
            rule.waitForText(s(R.string.st_largest), timeout = 30_000)
            rule.waitForText(s(R.string.st_images), timeout = 10_000)
            Thread.sleep(1500)
            TestSupport.shot(rule, "40-lagring")

            rule.onNodeWithTag("st_review").performClick()
            val copy = File(dir, "kopia/foto.png").absolutePath
            rule.waitUntil(30_000) { rule.onAllNodes(hasTestTag("dup_row_$copy")).fetchSemanticsNodes().isNotEmpty() }
            TestSupport.shot(rule, "41-dubbletter")
            rule.onNodeWithTag("dup_delete").performClick()
            rule.onNode(hasText(s(R.string.action_delete)) and hasClickAction()).performClick()
            rule.waitUntil(15_000) { !File(copy).exists() }
            assertTrue("originalet ska finnas kvar", File(dir, "foto.png").exists())
            rule.waitUntil(10_000) { rule.onAllNodes(hasTestTag("dup_row_$copy")).fetchSemanticsNodes().isEmpty() }
            TestSupport.shot(rule, "42-dubbletter-borttagna")
        } finally {
            scenario.close()
        }
    }

    /** Dubbletter direkt från listan till höger, och tillbaka till filerna med bakåt. */
    @Test fun duplicatesFromToolbar() {
        Settings.update { AppSettings(rememberLocation = false, backTwice = false) }
        val scenario = ActivityScenario.launch(MainActivity::class.java)
        try {
            rule.waitForText(s(R.string.active_panel), timeout = 15_000)
            rule.onNode(hasText(s(R.string.dup_title)) and hasAnyAncestor(hasTestTag("toolbar"))).performScrollTo().performClick()
            val copy = File(dir, "kopia/foto.png").absolutePath
            rule.waitUntil(30_000) { rule.onAllNodes(hasTestTag("dup_row_$copy")).fetchSemanticsNodes().isNotEmpty() }
            TestSupport.shot(rule, "43-dubbletter-fran-listan")
            androidx.test.uiautomator.UiDevice.getInstance(androidx.test.platform.app.InstrumentationRegistry.getInstrumentation()).pressBack()
            rule.waitForText(s(R.string.active_panel), timeout = 10_000)
            assertTrue(File(copy).exists()) // inget raderat utan att man ber om det
        } finally {
            scenario.close()
        }
    }

    /** Dubbletter i en vald mapp: markera mappen, tryck Dubbletter. Byt sedan till hela lagringen. */
    @Test fun duplicatesInChosenFolder() {
        val elsewhere = File(Environment.getExternalStorageDirectory(), "MilaffatDupAnnan").apply { deleteRecursively(); mkdirs() }
        val bytes = ByteArray(4096) { (it * 7).toByte() }
        File(elsewhere, "a.bin").writeBytes(bytes)
        File(elsewhere, "b.bin").writeBytes(bytes)
        Settings.update { AppSettings(rememberLocation = false, backTwice = false) }
        val scenario = ActivityScenario.launch(MainActivity::class.java)
        try {
            rule.waitForText(s(R.string.active_panel), timeout = 15_000)
            rule.onNodeWithTag("tree0").performScrollToNode(hasText("MilaffatDup"))
            rule.onNode(hasText("MilaffatDup") and hasAnyAncestor(hasTestTag("tree0"))).performTouchInput { longClick() }
            rule.waitUntil(5_000) { rule.onAllNodes(hasContentDescription(s(R.string.action_clear_selection))).fetchSemanticsNodes().isNotEmpty() }
            rule.onNode(hasText(s(R.string.dup_title)) and hasAnyAncestor(hasTestTag("toolbar"))).performScrollTo().performClick()

            val copy = File(dir, "kopia/foto.png").absolutePath
            val other = File(elsewhere, "b.bin").absolutePath
            val otherA = File(elsewhere, "a.bin").absolutePath
            fun row(p: String) = rule.onAllNodes(hasTestTag("dup_row_$p")).fetchSemanticsNodes().isNotEmpty()
            rule.waitUntil(30_000) { row(copy) || row(File(dir, "foto.png").absolutePath) }
            rule.onNodeWithTag("dup_folder").assertExists()
            org.junit.Assert.assertFalse("filer utanför mappen ska inte visas", row(other) || row(otherA))
            TestSupport.shot(rule, "44-dubbletter-i-mapp")

            rule.onNodeWithTag("dup_all").performClick()
            // Listan kan vara lång: skrolla fram raden
            fun found(p: String) = runCatching { rule.onNodeWithTag("dup_list").performScrollToNode(hasTestTag("dup_row_$p")); true }.getOrDefault(false)
            rule.waitUntil(60_000) { found(other) || found(otherA) }
        } finally {
            scenario.close()
            elsewhere.deleteRecursively()
        }
    }
}
