package app.milaffat

import app.milaffat.backup.Conflict
import app.milaffat.fs.IncomingItem
import app.milaffat.fs.IncomingLogic
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import java.io.File
import java.io.IOException
import java.util.Calendar

/** Ta emot filer från andra appar: säkra namn, delad text och spara med "om filen finns". */
class IncomingTest {
    @get:Rule val tmp = TemporaryFolder()

    private fun item(name: String, text: String) = IncomingItem(name, text.length.toLong()) { text.byteInputStream() }

    @Test fun safeNames() {
        assertEquals("kallelse.pdf", IncomingLogic.safeName("../../kallelse.pdf"))
        assertEquals("x.txt", IncomingLogic.safeName("/data/x.txt"))
        assertEquals("a_b.txt", IncomingLogic.safeName("a:b.txt"))
        assertEquals("dold", IncomingLogic.safeName(".dold"))
        assertEquals("fil", IncomingLogic.safeName(null))
        assertEquals("fil", IncomingLogic.safeName("  "))
        assertEquals("doc.pdf", IncomingLogic.withExtension("doc", "pdf"))
        assertEquals("doc.txt", IncomingLogic.withExtension("doc.txt", "pdf"))
    }

    @Test fun textNames() {
        val t = Calendar.getInstance().apply { set(2026, Calendar.DECEMBER, 17, 14, 5) }.timeInMillis
        assertEquals("Delad text 2026-12-17 1405.txt", IncomingLogic.textName(null, t, "Delad text"))
        assertEquals("Inköpslista.txt", IncomingLogic.textName("Inköpslista", t, "Delad text"))
        assertEquals("a_b.txt", IncomingLogic.textName("a:b.txt", t, "Delad text"))
    }

    @Test fun saveWithConflicts() {
        val dir = File(tmp.root, "Mål")
        val r1 = IncomingLogic.save(listOf(item("a.txt", "ett"), item("b.txt", "två")), dir, Conflict.KEEP_BOTH)
        assertEquals(2, r1.saved.size); assertEquals("ett", File(dir, "a.txt").readText())

        val skip = IncomingLogic.save(listOf(item("a.txt", "nytt")), dir, Conflict.SKIP)
        assertEquals(0, skip.saved.size); assertEquals(1, skip.skipped); assertEquals("ett", File(dir, "a.txt").readText())

        val both = IncomingLogic.save(listOf(item("a.txt", "nytt")), dir, Conflict.KEEP_BOTH)
        assertEquals("a (1).txt", both.saved.single().name); assertEquals("nytt", File(dir, "a (1).txt").readText())

        val over = IncomingLogic.save(listOf(item("a.txt", "ersatt")), dir, Conflict.OVERWRITE)
        assertEquals(1, over.saved.size); assertEquals("ersatt", File(dir, "a.txt").readText())
        assertFalse("ingen tmp-fil kvar", dir.listFiles()!!.any { it.name.endsWith(".milaffat-tmp") })
    }

    @Test fun unsafeNameStaysInFolder() {
        val dir = File(tmp.root, "In")
        IncomingLogic.save(listOf(item("../ut.txt", "x")), dir, Conflict.OVERWRITE)
        assertTrue(File(dir, "ut.txt").isFile)
        assertFalse(File(tmp.root, "ut.txt").exists())
    }

    @Test fun failedReadIsReported() {
        val dir = File(tmp.root, "Fel")
        val bad = IncomingItem("trasig.pdf", 10) { throw IOException("kan inte läsa") }
        val r = IncomingLogic.save(listOf(bad, item("ok.txt", "ok")), dir, Conflict.KEEP_BOTH)
        assertEquals(1, r.failed); assertEquals(listOf("ok.txt"), r.saved.map { it.name })
        assertTrue(r.error!!.contains("kan inte läsa"))
        assertFalse(File(dir, "trasig.pdf").exists())
    }
}
