package app.milaffat

import app.milaffat.backup.BackupEngine
import app.milaffat.backup.Conflict
import app.milaffat.backup.LocalRestore
import app.milaffat.backup.LocalTarget
import app.milaffat.backup.RestoreFmt
import app.milaffat.backup.Restorer
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import java.io.File

/** Återställning: senaste backupen, ett äldre datum, raderade filer, versioner och vad som händer om filen finns. */
class RestoreTest {
    @get:Rule val tmp = TemporaryFolder()

    private val t1 = RestoreFmt.time("2026-12-01_0200")
    private val t2 = RestoreFmt.time("2026-12-02_0200")
    private val t3 = RestoreFmt.time("2026-12-03_0200")

    /** Tre körningar: a.txt ändras två gånger, b.txt raderas, c.txt kommer till sist. */
    private fun backup(): Pair<File, File> = runBlocking {
        val src = File(tmp.root, "Docs").apply { mkdirs() }
        val dst = File(tmp.root, "Backup")
        val state = HashMap<String, String>()
        fun file(rel: String, text: String, time: Long) = File(src, rel).apply { parentFile!!.mkdirs(); writeText(text); setLastModified(time) }
        file("a.txt", "v1", t1 - 3_600_000); file("mapp/b.txt", "B", t1 - 3_600_000)
        BackupEngine.run(src, LocalTarget(dst, 90) { t1 }, state, mirror = true)
        file("a.txt", "v2", t2 - 3_600_000); File(src, "mapp/b.txt").delete()
        BackupEngine.run(src, LocalTarget(dst, 90) { t2 }, state, mirror = true)
        file("a.txt", "v3", t3 - 3_600_000); file("c.txt", "C", t3 - 3_600_000)
        BackupEngine.run(src, LocalTarget(dst, 90) { t3 }, state, mirror = true)
        src to dst
    }

    @Test fun latestSnapshotIncludesDeletedFiles() {
        val (_, dst) = backup()
        val r = LocalRestore(dst)
        assertEquals(listOf("2026-12-03_0200", "2026-12-02_0200"), r.stamps)
        val snap = r.snapshot(null).associateBy { it.rel }
        assertEquals(setOf("a.txt", "c.txt", "mapp/b.txt"), snap.keys)
        assertFalse(snap.getValue("a.txt").deleted)
        assertEquals(listOf("2026-12-03_0200", "2026-12-02_0200"), snap.getValue("a.txt").versions)
        assertTrue(snap.getValue("mapp/b.txt").deleted)
    }

    @Test fun snapshotAtOlderDate() {
        val (_, dst) = backup()
        val r = LocalRestore(dst)
        // Före körningen 2 dec: a = v1, b fanns, c fanns inte
        val old = r.snapshot("2026-12-02_0200").associateBy { it.rel }
        assertEquals(setOf("a.txt", "mapp/b.txt"), old.keys)
        assertEquals("2026-12-02_0200", r.versionAt("a.txt", "2026-12-02_0200"))
        assertEquals("v1", r.fileFor("a.txt", r.versionAt("a.txt", "2026-12-02_0200")).readText())
        // Före körningen 3 dec: a = v2
        assertEquals("v2", r.fileFor("a.txt", r.versionAt("a.txt", "2026-12-03_0200")).readText())
        assertNull("senaste a.txt finns kvar", r.versionAt("a.txt", null))
        assertEquals("2026-12-02_0200", r.versionAt("mapp/b.txt", null))
    }

    @Test fun restoreWithConflictModes() {
        val (_, dst) = backup()
        val r = LocalRestore(dst)
        val files = r.snapshot(null)
        val to = File(tmp.root, "Ut").apply { mkdirs() }
        File(to, "a.txt").writeText("lokal")

        val keep = Restorer.restore(r, files, to, Conflict.KEEP_BOTH, versionFor = { r.versionAt(it.rel, null) })
        assertEquals(3, keep.restored); assertEquals(0, keep.failed)
        assertEquals("lokal", File(to, "a.txt").readText())
        assertEquals("v3", File(to, "a (1).txt").readText())
        assertEquals("B", File(to, "mapp/b.txt").readText())

        val skip = Restorer.restore(r, files, to, Conflict.SKIP, versionFor = { r.versionAt(it.rel, null) })
        assertEquals(0, skip.restored); assertEquals(3, skip.skipped)

        val over = Restorer.restore(r, files.filter { it.rel == "a.txt" }, to, Conflict.OVERWRITE, versionFor = { "2026-12-02_0200" })
        assertEquals(1, over.restored)
        assertEquals("v1", File(to, "a.txt").readText())
        assertFalse("ingen tmp-fil kvar", to.listFiles()!!.any { it.name.endsWith(".milaffat-tmp") })
    }

    @Test fun selectionAndFolders() {
        val (_, dst) = backup()
        val files = LocalRestore(dst).snapshot(null)
        val (dirs, direct) = Restorer.children(files, "")
        assertEquals(listOf("mapp"), dirs)
        assertEquals(listOf("a.txt", "c.txt"), direct.map { it.rel })
        assertEquals(listOf("mapp/b.txt"), Restorer.children(files, "mapp").second.map { it.rel })
        assertEquals(setOf("mapp/b.txt", "c.txt"), Restorer.selectedFiles(files, setOf("mapp", "c.txt")).map { it.rel }.toSet())
    }

    @Test fun unsafePathsAreNotWritten() {
        val (_, dst) = backup()
        val r = LocalRestore(dst)
        val to = File(tmp.root, "Ut2").apply { mkdirs() }
        val evil = app.milaffat.backup.RestoreFile("../../utanfor.txt", 1, 0)
        val res = Restorer.restore(r, listOf(evil), to, Conflict.OVERWRITE, versionFor = { null })
        assertEquals(0, res.restored)
        assertFalse(File(tmp.root, "utanfor.txt").exists())
    }

    @Test fun freeName() {
        val d = tmp.newFolder("n")
        File(d, "x.jpg").writeText("1"); File(d, "x (1).jpg").writeText("2")
        assertEquals("x (2).jpg", Restorer.freeName(File(d, "x.jpg")).name)
        assertEquals("ny", Restorer.freeName(File(d, "ny")).name)
    }
}
