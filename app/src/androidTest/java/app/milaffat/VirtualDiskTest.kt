package app.milaffat

import android.content.Context
import android.util.Log
import androidx.test.core.app.ApplicationProvider
import androidx.test.ext.junit.runners.AndroidJUnit4
import app.milaffat.backup.BackupEngine
import app.milaffat.backup.Disk
import app.milaffat.backup.DiskMatch
import app.milaffat.backup.Disks
import app.milaffat.backup.LocalTarget
import kotlinx.coroutines.runBlocking
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Assume.assumeTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import java.io.File

/**
 * En riktig (virtuell) löstagbar disk i emulatorn, som ett SD-kort via OTG:
 * Android hittar den, appen skriver till den, den kopplas ur och i igen (samma kort),
 * och efter formatering räknas den som ett annat kort.
 */
@RunWith(AndroidJUnit4::class)
class VirtualDiskTest {
    private val ctx: Context get() = ApplicationProvider.getApplicationContext()
    private fun sh(cmd: String) = TestSupport.shell(cmd).also { Log.i("VirtualDisk", "$cmd -> ${it.trim()}") }

    private fun waitFor(ms: Long, ok: () -> Boolean): Boolean {
        val end = System.currentTimeMillis() + ms
        while (System.currentTimeMillis() < end) { if (ok()) return true; Thread.sleep(500) }
        return ok()
    }

    private fun removable() = Disks.list(ctx).filter { it.removable }

    /** Volym-id för disken, t.ex. "public:7,1". */
    private fun volumeId(uuid: String?): String? = sh("sm list-volumes public").lines()
        .map { it.trim().split(Regex("\\s+")) }
        .firstOrNull { it.size >= 3 && it[2].equals(uuid, ignoreCase = true) }?.get(0)
        ?: sh("sm list-volumes public").lines().firstOrNull { it.startsWith("public:") }?.substringBefore(' ')

    @Before fun setup() {
        TestSupport.grantPermissions()
        Disks.override = null
    }

    @After fun teardown() {
        sh("sm set-virtual-disk false")
    }

    @Test fun realRemovableDisk() {
        val before = removable().map { it.path }.toSet()
        sh("sm set-virtual-disk true")
        val disk = waitFor(30_000) { sh("sm list-disks").lines().any { it.startsWith("disk:") } }
        assumeTrue("Emulatorn kunde inte skapa en virtuell disk", disk)
        val diskId = sh("sm list-disks").lines().first { it.startsWith("disk:") }.trim()
        if (sh("sm list-volumes public").lines().none { it.contains("mounted") }) sh("sm partition $diskId public")
        val found = waitFor(90_000) { removable().any { it.path !in before } }
        assumeTrue("Den virtuella disken monterades inte", found)

        // Android visar disken som löstagbar, med id och storlek
        val d: Disk = removable().first { it.path !in before }
        Log.i("VirtualDisk", "disk: $d")
        assertTrue(d.uuid != null && d.total > 0)

        // Appen kan skriva en backup dit och känna igen disken
        val ref = Disks.refFor(d)
        assertTrue("märkfilen skrevs", ref.marker.isNotEmpty())
        val src = File(ctx.cacheDir, "vd-src").apply { deleteRecursively(); mkdirs(); File(this, "a.txt").writeText("A") }
        val r = runBlocking { BackupEngine.run(src, LocalTarget(File(d.path, "Backup")), HashMap(), mirror = false) }
        assertEquals(null, r.error)
        assertEquals("A", File(d.path, "Backup/a.txt").readText())
        assertEquals(d.path, (Disks.match(ctx, ref) as DiskMatch.Found).disk.path)

        // Koppla ur: disken saknas
        val vol = volumeId(d.uuid)!!
        sh("sm unmount $vol")
        assertTrue("disken försvann", waitFor(30_000) { Disks.match(ctx, ref) == DiskMatch.Missing })

        // Samma kort tillbaka: känns igen
        sh("sm mount $vol")
        assertTrue("samma kort hittades igen", waitFor(30_000) { Disks.match(ctx, ref) is DiskMatch.Found })

        // Formaterat kort (nytt id, ingen märkfil) = ett annat kort
        // (I emulatorn går ett kort efter "sm format" inte att montera, så kortet partitioneras och formateras om i stället:
        // samma sak som när kortet raderas i en dator, det får ett nytt id.)
        sh("sm partition $diskId public")
        assertTrue("kortet kom tillbaka", waitFor(60_000) { removable().any { it.path !in before && it.uuid != d.uuid } })
        Log.i("VirtualDisk", "nytt id: ${removable().map { it.uuid }}")
        val ok = waitFor(60_000) { Disks.match(ctx, ref) is DiskMatch.Other }
        assertTrue(
            "formaterat kort räknas som annat kort. ref=$ref, nu=${Disks.match(ctx, ref)}, diskar=${removable().map { it to Disks.readMarker(it) }}, " +
                "volymer=${sh("sm list-volumes public").trim()}",
            ok,
        )
        Log.i("VirtualDisk", "efter format: ${removable()}")
    }
}
