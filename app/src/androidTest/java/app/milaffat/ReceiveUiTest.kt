package app.milaffat

import android.app.Instrumentation
import android.content.ComponentName
import android.content.Context
import android.content.Intent
import android.net.Uri
import android.os.Environment
import androidx.compose.ui.test.*
import androidx.compose.ui.test.junit4.createEmptyComposeRule
import androidx.test.core.app.ActivityScenario
import androidx.test.core.app.ApplicationProvider
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import app.milaffat.fs.Incoming
import app.milaffat.fs.Intents
import app.milaffat.widget.WidgetOpen
import org.junit.After
import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import java.io.File

/**
 * Andra appar → Milaffat: Milaffat finns i Androids Dela och Öppna med,
 * "Spara i Milaffat" för en och flera filer och för text, "om filen finns",
 * och Öppna med för PDF, bild och okänd typ med "Spara kopia".
 */
@RunWith(AndroidJUnit4::class)
class ReceiveUiTest {
    @get:Rule val rule = createEmptyComposeRule()
    private val ctx: Context get() = ApplicationProvider.getApplicationContext()
    private val inst = InstrumentationRegistry.getInstrumentation()
    private val root = Environment.getExternalStorageDirectory()
    private val src = File(root, "MilaffatDelaKalla")
    private val dst = File(root, "MilaffatDelaMal")
    private var scenario: ActivityScenario<ReceiveActivity>? = null
    private var monitor: Instrumentation.ActivityMonitor? = null

    @Before fun setup() {
        TestSupport.grantPermissions()
        TestSupport.createFiles()
        listOf(src, dst).forEach { it.deleteRecursively() }
        src.mkdirs(); dst.mkdirs()
        File(src, "kallelse.pdf").writeBytes(File(TestSupport.root, "dokument.pdf").readBytes())
        File(src, "lista.txt").writeText("Mjölk")
        File(src, "bild.png").writeBytes(File(TestSupport.root, "bild.png").readBytes())
        File(src, "data.bin").writeBytes(ByteArray(300) { it.toByte() })
        Incoming.setLastDir(ctx, dst.path)
    }

    @After fun teardown() {
        runCatching { scenario?.close() }
        monitor?.let { inst.removeMonitor(it) }
        listOf(src, dst).forEach { it.deleteRecursively() }
    }

    private fun uri(name: String): Uri = Intents.uriFor(ctx, File(src, name))
    private fun has(tag: String) = rule.onAllNodes(hasTestTag(tag)).fetchSemanticsNodes().isNotEmpty()
    private fun waitTag(tag: String, t: Long = 15_000) = rule.waitUntil(t) { has(tag) }

    private fun launch(i: Intent) {
        runCatching { scenario?.close() }
        scenario = ActivityScenario.launch(i.setClass(ctx, ReceiveActivity::class.java).addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION))
    }

    private fun share(vararg names: String) = launch(
        if (names.size == 1) Intent(Intent.ACTION_SEND).setType("*/*").putExtra(Intent.EXTRA_STREAM, uri(names[0]))
        else Intent(Intent.ACTION_SEND_MULTIPLE).setType("*/*").putParcelableArrayListExtra(Intent.EXTRA_STREAM, ArrayList(names.map { uri(it) })),
    )

    /** Det här var felet: Milaffat fanns inte med när man delar eller öppnar en fil från en annan app. */
    @Test fun registeredInShareAndOpenWith() {
        val pm = ctx.packageManager
        val me = ComponentName(ctx, ReceiveActivity::class.java).className
        fun finds(i: Intent) = pm.queryIntentActivities(i, 0).any { it.activityInfo.packageName == ctx.packageName && it.activityInfo.name == me }
        assertTrue("Dela en PDF", finds(Intent(Intent.ACTION_SEND).setType("application/pdf")))
        assertTrue("Dela flera bilder", finds(Intent(Intent.ACTION_SEND_MULTIPLE).setType("image/jpeg")))
        assertTrue("Dela text", finds(Intent(Intent.ACTION_SEND).setType("text/plain")))
        val content = Uri.parse("content://x/y")
        listOf("application/pdf", "image/jpeg", "text/plain", "video/mp4", "audio/mpeg", "application/zip",
            "application/vnd.openxmlformats-officedocument.wordprocessingml.document", "application/x-x509-ca-cert").forEach { m ->
            assertTrue("Öppna med $m", finds(Intent(Intent.ACTION_VIEW).setDataAndType(content, m)))
        }
    }

    @Test fun shareOneFileToPickedFolder() {
        Incoming.setLastDir(ctx, root.path)
        share("kallelse.pdf")
        waitTag("rc_item_kallelse.pdf")
        // Välj mappen med mappväljaren
        rule.onNodeWithTag("rc_pick").performClick()
        waitTag("folder_picker")
        rule.onNodeWithTag("picker_list").performScrollToNode(hasTestTag("picker_${dst.name}"))
        rule.onNodeWithTag("picker_${dst.name}").performClick()
        rule.waitUntil(5_000) { rule.onAllNodes(hasText(dst.name, substring = true) and hasTestTag("picker_path")).fetchSemanticsNodes().isNotEmpty() }
        rule.onNodeWithTag("picker_ok").performClick()
        rule.waitUntil(5_000) { rule.onAllNodes(hasTestTag("rc_dir") and hasText(dst.name, substring = true), useUnmergedTree = true).fetchSemanticsNodes().isNotEmpty() }
        TestSupport.shot(rule, "98-dela-spara-i-milaffat")
        rule.onNodeWithTag("rc_save").performClick()
        waitTag("rc_done")
        assertArrayEquals(File(src, "kallelse.pdf").readBytes(), File(dst, "kallelse.pdf").readBytes())
        assertEquals("mappen kommer ihåg", dst.path, Incoming.lastDir(ctx))
        TestSupport.shot(rule, "98b-dela-klart")

        // "Visa i Milaffat" öppnar Milaffat i mappen
        var sent: Intent? = null
        monitor = object : Instrumentation.ActivityMonitor(MainActivity::class.java.name, null, true) {
            override fun onStartActivity(intent: Intent): Instrumentation.ActivityResult? {
                if (intent.component?.className == MainActivity::class.java.name) { sent = intent; return Instrumentation.ActivityResult(0, null) }
                return null
            }
        }.also { inst.addMonitor(it) }
        rule.onNodeWithTag("rc_show").performClick()
        rule.waitUntil(10_000) { sent != null }
        assertEquals(WidgetOpen.path(dst.path), sent!!.getStringExtra(WidgetOpen.EXTRA))
    }

    @Test fun shareManyWithConflicts() {
        File(dst, "lista.txt").writeText("Gammal")
        // Hoppa över: bara den nya filen sparas
        share("lista.txt", "bild.png")
        waitTag("rc_item_bild.png")
        rule.onNodeWithTag("rc_skip").performClick()
        rule.onNodeWithTag("rc_save").performClick()
        waitTag("rc_done")
        assertEquals("Gammal", File(dst, "lista.txt").readText())
        assertTrue(File(dst, "bild.png").isFile)
        // Behåll båda
        share("lista.txt")
        waitTag("rc_item_lista.txt")
        rule.onNodeWithTag("rc_keep_both").performClick()
        rule.onNodeWithTag("rc_save").performClick()
        waitTag("rc_done")
        assertEquals("Mjölk", File(dst, "lista (1).txt").readText())
        // Skriv över
        share("lista.txt")
        waitTag("rc_item_lista.txt")
        rule.onNodeWithTag("rc_overwrite").performClick()
        rule.onNodeWithTag("rc_save").performClick()
        waitTag("rc_done")
        assertEquals("Mjölk", File(dst, "lista.txt").readText())
    }

    @Test fun shareText() {
        launch(Intent(Intent.ACTION_SEND).setType("text/plain").putExtra(Intent.EXTRA_TEXT, "Ägg och bröd").putExtra(Intent.EXTRA_SUBJECT, "Inköpslista"))
        waitTag("rc_item_Inköpslista.txt")
        rule.onNodeWithTag("rc_save").performClick()
        waitTag("rc_done")
        assertEquals("Ägg och bröd", File(dst, "Inköpslista.txt").readText())
    }

    @Test fun openPdfImageAndUnknownFromOtherApp() {
        // PDF öppnas direkt i Milaffats visare
        launch(Intent(Intent.ACTION_VIEW).setDataAndType(uri("kallelse.pdf"), "application/pdf"))
        waitTag("pdf_page_0", 20_000)
        waitTag("rc_save_copy")
        TestSupport.shot(rule, "99-oppna-pdf-fran-annan-app")
        // Spara kopia i en mapp
        rule.onNodeWithTag("rc_save_copy").performClick()
        waitTag("rc_panel")
        rule.onNodeWithTag("rc_save").performClick()
        waitTag("rc_done")
        assertArrayEquals(File(src, "kallelse.pdf").readBytes(), File(dst, "kallelse.pdf").readBytes())
        // Stäng: tillbaka till visaren
        rule.onNodeWithTag("rc_close").performClick()
        waitTag("pdf_page_0")

        // Bild
        launch(Intent(Intent.ACTION_VIEW).setDataAndType(uri("bild.png"), "image/png"))
        waitTag("zoom_image", 20_000)
        waitTag("rc_save_copy")

        // En typ som Milaffat inte kan visa: direkt till Spara
        launch(Intent(Intent.ACTION_VIEW).setDataAndType(uri("data.bin"), "application/octet-stream"))
        waitTag("rc_panel", 20_000)
        waitTag("rc_item_data.bin")
        rule.onNodeWithTag("rc_save").performClick()
        waitTag("rc_done")
        assertEquals(300L, File(dst, "data.bin").length())
    }
}
