package app.milaffat

import app.milaffat.backup.BackupEngine
import app.milaffat.backup.BackupTarget
import app.milaffat.backup.LocalTarget
import app.milaffat.backup.Repeat
import app.milaffat.backup.Schedule
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import java.io.File
import java.io.IOException
import java.util.Calendar

class BackupTest {
    @get:Rule val tmp = TemporaryFolder()

    private fun src(): File = File(tmp.root, "DCIM").apply {
        File(this, "Camera").mkdirs()
        File(this, "Camera/a.jpg").writeText("A")
        File(this, "Camera/b.jpg").writeText("BB")
        File(this, ".thumbnails").mkdirs()
        File(this, ".thumbnails/x.jpg").writeText("t")
    }

    @Test fun copiesOnlyNewAndChanged() = runBlocking {
        val s = src()
        val dst = File(tmp.root, "Backup")
        val state = HashMap<String, String>()
        val r1 = BackupEngine.run(s, LocalTarget(dst), state, mirror = false)
        assertEquals(2, r1.copied)
        assertEquals(3L, r1.bytes)
        assertEquals("A", File(dst, "Camera/a.jpg").readText())
        assertFalse("dolda mappar hoppas över", File(dst, ".thumbnails").exists())

        // Inget nytt: inget kopieras
        assertEquals(0, BackupEngine.run(s, LocalTarget(dst), state, mirror = false).copied)

        // En ny och en ändrad fil
        File(s, "Camera/c.jpg").writeText("CCC")
        File(s, "Camera/a.jpg").apply { writeText("A2"); setLastModified(lastModified() + 5000) }
        val r3 = BackupEngine.run(s, LocalTarget(dst), state, mirror = false)
        assertEquals(2, r3.copied)
        assertEquals("A2", File(dst, "Camera/a.jpg").readText())

        // Borttagen i källan finns kvar i målet utan spegling
        File(s, "Camera/b.jpg").delete()
        BackupEngine.run(s, LocalTarget(dst), state, mirror = false)
        assertTrue(File(dst, "Camera/b.jpg").exists())
        assertFalse(state.containsKey("Camera/b.jpg"))
    }

    @Test fun mirrorRemovesAndKeepsVersions() = runBlocking {
        val s = src()
        val dst = File(tmp.root, "Backup")
        val state = HashMap<String, String>()
        BackupEngine.run(s, LocalTarget(dst, keepDays = 30), state, mirror = true)
        File(s, "Camera/b.jpg").delete()
        File(s, "Camera/a.jpg").apply { writeText("ny"); setLastModified(lastModified() + 5000) }
        val r = BackupEngine.run(s, LocalTarget(dst, keepDays = 30), state, mirror = true)
        assertEquals(1, r.removed)
        assertFalse(File(dst, "Camera/b.jpg").exists())
        assertEquals("ny", File(dst, "Camera/a.jpg").readText())
        val versions = File(dst, LocalTarget.VERSIONS).listFiles()!!.single()
        assertEquals("A", File(versions, "Camera/a.jpg").readText())
        assertEquals("BB", File(versions, "Camera/b.jpg").readText())

        // Gamla versioner rensas
        val later = LocalTarget(dst, keepDays = 30, now = { System.currentTimeMillis() + 31L * 86_400_000 })
        later.pruneVersions()
        assertFalse(File(dst, LocalTarget.VERSIONS).exists())
    }

    @Test fun lostStateDoesNotCopyAgain() = runBlocking {
        val s = src()
        val dst = File(tmp.root, "Backup")
        BackupEngine.run(s, LocalTarget(dst), HashMap(), mirror = false)
        val r = BackupEngine.run(s, LocalTarget(dst), HashMap(), mirror = false)
        assertEquals(0, r.copied)
    }

    @Test fun stopsWhenTargetIsDown() = runBlocking {
        val s = File(tmp.root, "many").apply { mkdirs(); repeat(10) { File(this, "f$it").writeText("x") } }
        var calls = 0
        val down = object : BackupTarget {
            override fun put(source: File, rel: String) { calls++; throw IOException("NAS svarade inte") }
            override fun remove(rel: String) {}
        }
        val state = HashMap<String, String>()
        val r = BackupEngine.run(s, down, state, mirror = false)
        assertEquals(3, calls)
        assertEquals(0, r.copied)
        assertTrue(r.error!!.contains("NAS svarade inte"))
        assertTrue(state.isEmpty())
        assertTrue(BackupEngine.run(File(tmp.root, "saknas"), down, state, false).error != null)
    }

    @Test fun schedule() {
        val c = Calendar.getInstance().apply { set(2026, Calendar.DECEMBER, 7, 13, 44, 0); set(Calendar.MILLISECOND, 0) } // måndag
        val now = c.timeInMillis
        assertNull(Schedule.next(Repeat.MANUAL, 2, 1, now))
        val daily = Calendar.getInstance().apply { timeInMillis = Schedule.next(Repeat.DAILY, 2, 1, now)!! }
        assertEquals(8, daily.get(Calendar.DAY_OF_MONTH)); assertEquals(2, daily.get(Calendar.HOUR_OF_DAY))
        val later = Calendar.getInstance().apply { timeInMillis = Schedule.next(Repeat.DAILY, 20, 1, now)!! }
        assertEquals(7, later.get(Calendar.DAY_OF_MONTH)); assertEquals(20, later.get(Calendar.HOUR_OF_DAY))
        val sun = Calendar.getInstance().apply { timeInMillis = Schedule.next(Repeat.WEEKLY, 3, Calendar.SUNDAY, now)!! }
        assertEquals(Calendar.SUNDAY, sun.get(Calendar.DAY_OF_WEEK)); assertEquals(13, sun.get(Calendar.DAY_OF_MONTH))
        // Samma veckodag men tiden har passerat: nästa vecka
        val mon = Calendar.getInstance().apply { timeInMillis = Schedule.next(Repeat.WEEKLY, 9, Calendar.MONDAY, now)!! }
        assertEquals(14, mon.get(Calendar.DAY_OF_MONTH))
    }
}
