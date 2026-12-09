package app.milaffat

import android.graphics.Bitmap
import android.graphics.Color
import androidx.compose.ui.test.*
import androidx.test.ext.junit.runners.AndroidJUnit4
import app.milaffat.TestSupport.waitForText
import app.milaffat.fs.ArchiveFormat
import app.milaffat.fs.Archives
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Test
import org.junit.runner.RunWith
import java.io.ByteArrayOutputStream
import java.io.File
import java.util.zip.ZipEntry
import java.util.zip.ZipOutputStream

/** Visa innehåll i ZIP och 7Z: bläddra som i en mapp, miniatyrer, öppna, packa upp en fil, lösenord. */
@RunWith(AndroidJUnit4::class)
class ArchiveBrowseUiTest : UiTestBase("MilaffatVisaArkiv") {

    private fun png(): ByteArray = ByteArrayOutputStream().also {
        Bitmap.createBitmap(200, 140, Bitmap.Config.ARGB_8888).apply { eraseColor(Color.rgb(40, 120, 90)) }
            .compress(Bitmap.CompressFormat.PNG, 100, it)
    }.toByteArray()

    private fun zip(f: File, entries: Map<String, ByteArray>) = ZipOutputStream(f.outputStream()).use { z ->
        entries.forEach { (n, b) -> z.putNextEntry(ZipEntry(n)); z.write(b); z.closeEntry() }
    }

    private fun openContents(name: String) {
        tapFile(name)
        rule.onNode(hasText(s(R.string.arc_show_contents)) and hasAnyAncestor(isDialog())).performClick()
        waitTag("arc_browser")
    }

    private fun item(name: String) = rule.onNodeWithTag("arc_item_$name")

    @Test fun browseZipLikeAFolder() {
        start { d ->
            zip(File(d, "semester.zip"), mapOf(
                "foton/strand.png" to png(),
                "foton/notis.txt" to "Glass vid stranden".toByteArray(),
                "lasmig.txt" to "Läs mig först".toByteArray(),
            ))
        }
        openFolder()
        openContents("semester.zip")
        waitTag("arc_item_foton")
        waitTag("arc_item_lasmig.txt")
        TestSupport.shot(rule, "75-zip-innehall")
        item("foton").performClick()
        // Miniatyr av bilden i arkivet
        waitTag("arc_thumb_strand.png", unmerged = true, timeout = 15_000)
        TestSupport.shot(rule, "76-zip-mapp-med-bild")

        // Tryck öppnar filen, bakåt kommer tillbaka till samma mapp i arkivet
        item("notis.txt").performClick()
        rule.waitForText("Glass vid stranden", substring = true, timeout = 15_000)
        back()
        waitTag("arc_browser")
        waitTag("arc_item_strand.png")

        // Håll inne packar upp bara den filen bredvid arkivet
        item("notis.txt").performTouchInput { longClick() }
        val out = File(dir, "notis.txt")
        rule.waitUntil(10_000) { out.exists() }
        assertEquals("Glass vid stranden", out.readText())

        // Bakåt (telefonens knapp): först upp till roten i arkivet, sedan stängs visningen
        TestSupport.pressBack()
        waitTag("arc_item_lasmig.txt")
        TestSupport.pressBack()
        rule.waitUntil(5_000) { rule.onAllNodesWithTag("arc_browser").fetchSemanticsNodes().isEmpty() }
    }

    @Test fun protectedZipAndSevenZ() {
        start { d ->
            val src = File(d, "kalla").apply { mkdirs() }
            File(src, "hemligt.txt").writeText("Kod 4711")
            runBlocking {
                Archives.pack(listOf(File(src, "hemligt.txt")), File(d, "skyddat.zip"), ArchiveFormat.ZIP, password = "Kanel-7429!".toCharArray())
                Archives.pack(listOf(src), File(d, "packat.7z"), ArchiveFormat.SEVEN_Z)
            }
            src.deleteRecursively()
        }
        openFolder()
        openContents("skyddat.zip")
        waitTag("arc_item_hemligt.txt", timeout = 20_000)
        item("hemligt.txt").performClick()
        // Lösenord frågas, fel först och sedan rätt
        waitTag("arc_unlock_pw")
        rule.onNodeWithTag("arc_unlock_pw").performTextInput("fel")
        rule.onNodeWithTag("arc_unlock").performClick()
        rule.waitForText(s(R.string.arc_wrong_password), timeout = 10_000)
        rule.onNodeWithTag("arc_unlock_pw").performTextClearance()
        rule.onNodeWithTag("arc_unlock_pw").performTextInput("Kanel-7429!")
        TestSupport.shot(rule, "77-zip-innehall-losenord")
        rule.onNodeWithTag("arc_unlock").performClick()
        rule.waitForText("Kod 4711", substring = true, timeout = 15_000)
        back()
        waitTag("arc_browser")
        TestSupport.pressBack()
        rule.waitUntil(5_000) { rule.onAllNodesWithTag("arc_browser").fetchSemanticsNodes().isEmpty() }

        openContents("packat.7z")
        waitTag("arc_item_kalla")
        item("kalla").performClick()
        waitTag("arc_item_hemligt.txt")
        item("hemligt.txt").performClick()
        rule.waitForText("Kod 4711", substring = true, timeout = 15_000)
        back()
    }
}
