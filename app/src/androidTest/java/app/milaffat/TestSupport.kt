package app.milaffat

import android.graphics.Bitmap
import android.graphics.Color
import android.graphics.Paint
import android.graphics.pdf.PdfDocument
import android.os.Environment
import androidx.compose.ui.graphics.asAndroidBitmap
import androidx.compose.ui.test.SemanticsMatcher
import androidx.compose.ui.test.captureToImage
import androidx.compose.ui.test.hasText
import androidx.compose.ui.test.junit4.ComposeTestRule
import androidx.compose.ui.test.onLast
import androidx.test.platform.app.InstrumentationRegistry
import java.io.File
import java.io.FileInputStream
import java.nio.ByteBuffer
import java.nio.ByteOrder
import java.util.zip.ZipEntry
import java.util.zip.ZipOutputStream
import kotlin.math.sin

object TestSupport {
    val root: File get() = File(Environment.getExternalStorageDirectory(), "MilaffatTest")
    val shots: File get() = File(Environment.getExternalStorageDirectory(), "Download/milaffat-shots")

    fun shell(cmd: String): String {
        val pfd = InstrumentationRegistry.getInstrumentation().uiAutomation.executeShellCommand(cmd)
        return FileInputStream(pfd.fileDescriptor).use { it.readBytes().decodeToString() }.also { pfd.close() }
    }

    fun grantPermissions() {
        val pkg = InstrumentationRegistry.getInstrumentation().targetContext.packageName
        shell("appops set --uid $pkg MANAGE_EXTERNAL_STORAGE allow")
        shell("appops set $pkg MANAGE_EXTERNAL_STORAGE allow")
        shell("pm grant $pkg android.permission.POST_NOTIFICATIONS")
        // Emulatorns egna "svarar inte"-rutor (t.ex. Pixel Launcher) ska inte ta våra tryck
        shell("settings put global hide_error_dialogs 1")
        dismissSystemDialogs()
    }

    /** Stänger en "… svarar inte"-ruta från systemet om en sådan visas (trycker Vänta). */
    fun dismissSystemDialogs() {
        val d = androidx.test.uiautomator.UiDevice.getInstance(InstrumentationRegistry.getInstrumentation())
        repeat(3) {
            val wait = d.findObject(androidx.test.uiautomator.By.res("android", "aerr_wait"))
                ?: d.findObject(androidx.test.uiautomator.By.text(java.util.regex.Pattern.compile("Wait|Vänta")).pkg("android"))
                ?: return
            // Rutan kan försvinna av sig själv mellan sökning och tryck
            runCatching { wait.click() }
            d.waitForIdle()
        }
    }

    /** Telefonens bakåtknapp, efter att eventuella systemrutor stängts. */
    fun pressBack() {
        dismissSystemDialogs()
        androidx.test.uiautomator.UiDevice.getInstance(InstrumentationRegistry.getInstrumentation()).pressBack()
    }

    /** Skapar testfiler: text, bild, pdf, ljud och docx. */
    fun createFiles() {
        root.deleteRecursively()
        root.mkdirs()
        File(root, "anteckning.txt").writeText("Hej Milaffat\nRad två\n")
        File(root, "bild.png").outputStream().use { out ->
            val b = Bitmap.createBitmap(320, 200, Bitmap.Config.ARGB_8888)
            b.eraseColor(Color.rgb(184, 137, 47))
            b.compress(Bitmap.CompressFormat.PNG, 100, out)
        }
        File(root, "dokument.pdf").outputStream().use { out ->
            val pdf = PdfDocument()
            for (n in 1..2) {
                val page = pdf.startPage(PdfDocument.PageInfo.Builder(300, 420, n).create())
                page.canvas.drawText("Milaffat PDF sida $n", 30f, 60f, Paint().apply { textSize = 18f })
                pdf.finishPage(page)
            }
            pdf.writeTo(out)
            pdf.close()
        }
        writeWav(File(root, "ton.wav"))
        writeDocx(File(root, "rapport.docx"))
        File(root, "Undermapp").mkdirs()
        File(root, "Undermapp/inne.txt").writeText("inne")
    }

    private fun writeWav(f: File) {
        val rate = 22050
        val samples = rate * 2
        val data = ByteBuffer.allocate(samples * 2).order(ByteOrder.LITTLE_ENDIAN)
        for (i in 0 until samples) data.putShort((sin(2 * Math.PI * 440 * i / rate) * 8000).toInt().toShort())
        val header = ByteBuffer.allocate(44).order(ByteOrder.LITTLE_ENDIAN).apply {
            put("RIFF".toByteArray()); putInt(36 + samples * 2); put("WAVE".toByteArray())
            put("fmt ".toByteArray()); putInt(16); putShort(1); putShort(1); putInt(rate); putInt(rate * 2); putShort(2); putShort(16)
            put("data".toByteArray()); putInt(samples * 2)
        }
        f.outputStream().use { it.write(header.array()); it.write(data.array()) }
    }

    private fun writeDocx(f: File) {
        val doc = """<?xml version="1.0" encoding="UTF-8" standalone="yes"?>
<w:document xmlns:w="http://schemas.openxmlformats.org/wordprocessingml/2006/main"><w:body>
<w:p><w:pPr><w:pStyle w:val="Heading1"/></w:pPr><w:r><w:t>Rubrik ett</w:t></w:r></w:p>
<w:p><w:r><w:t xml:space="preserve">Vanlig text och </w:t></w:r><w:r><w:rPr><w:b/></w:rPr><w:t>fet text</w:t></w:r></w:p>
<w:tbl><w:tr><w:tc><w:p><w:r><w:t>Cell A</w:t></w:r></w:p></w:tc><w:tc><w:p><w:r><w:t>Cell B</w:t></w:r></w:p></w:tc></w:tr></w:tbl>
</w:body></w:document>"""
        ZipOutputStream(f.outputStream()).use { z ->
            z.putNextEntry(ZipEntry("word/document.xml")); z.write(doc.toByteArray()); z.closeEntry()
        }
    }

    /** Sparar en skärmbild (JPEG, halv storlek) som workflowen skriver ut i loggen. */
    fun shot(rule: ComposeTestRule, name: String) {
        rule.waitForIdle()
        runCatching {
            // Hela skärmen, så att dialogrutor också syns
            val bmp = InstrumentationRegistry.getInstrumentation().uiAutomation.takeScreenshot()
                ?: rule.onAllNodes(androidx.compose.ui.test.isRoot()).onLast().captureToImage().asAndroidBitmap()
            val small = Bitmap.createScaledBitmap(bmp, bmp.width / 2, bmp.height / 2, true)
            shots.mkdirs()
            File(shots, "$name.jpg").outputStream().use { small.compress(Bitmap.CompressFormat.JPEG, 70, it) }
        }
    }

    fun ComposeTestRule.waitForText(text: String, substring: Boolean = false, timeout: Long = 10_000) {
        waitUntil(timeout) {
            onAllNodes(hasText(text, substring = substring, ignoreCase = true)).fetchSemanticsNodes().isNotEmpty()
        }
    }

    /** Väntar tills noden ligger still (listan har slutat ladda och flytta på sig). */
    fun ComposeTestRule.waitStable(matcher: SemanticsMatcher, timeout: Long = 10_000) {
        var last: androidx.compose.ui.geometry.Rect? = null
        var still = 0
        waitUntil(timeout) {
            val b = onAllNodes(matcher).fetchSemanticsNodes().singleOrNull()?.boundsInRoot
            if (b != null && b == last) still++ else still = 0
            last = b
            Thread.sleep(150)
            still >= 3
        }
    }

    fun ComposeTestRule.waitGone(matcher: SemanticsMatcher, timeout: Long = 10_000) {
        waitUntil(timeout) { onAllNodes(matcher).fetchSemanticsNodes().isEmpty() }
    }
}
