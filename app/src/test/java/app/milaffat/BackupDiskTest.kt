package app.milaffat

import app.milaffat.backup.BackupJob
import app.milaffat.backup.BackupMode
import app.milaffat.backup.Disk
import app.milaffat.backup.DiskMatch
import app.milaffat.backup.DiskMatcher
import app.milaffat.backup.DiskRef
import app.milaffat.backup.Disks
import app.milaffat.backup.Repeat
import app.milaffat.backup.Schedule
import app.milaffat.net.Proto
import app.milaffat.net.RemoteConn
import app.milaffat.ui.backup.BackupTargets
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import java.io.File
import java.util.Calendar

/** Diskar (OTG/USB/SSD), schema med minuter och flera mål per jobb. */
class BackupDiskTest {
    @get:Rule val tmp = TemporaryFolder()

    private val phone = Disk("/storage/emulated/0", null, "Intern", 128_000_000_000, 40_000_000_000, removable = false)
    private val sandisk = Disk("/storage/1A2B-3C4D", "1A2B-3C4D", "SanDisk", 64_000_000_000, 30_000_000_000, removable = true)
    private val other = Disk("/storage/9F9F-0001", "9F9F-0001", "Kingston", 32_000_000_000, 1_000_000_000, removable = true)

    @Test fun sameSizeAllowsSmallDifference() {
        assertTrue(DiskMatcher.sameSize(64_000_000_000, 63_000_000_000))
        assertFalse(DiskMatcher.sameSize(64_000_000_000, 32_000_000_000))
        assertTrue("okänd storlek räknas som lika", DiskMatcher.sameSize(0, 32_000_000_000))
    }

    @Test fun findsDiskByMarker() {
        val ref = DiskRef("ANNAT-ID", 1, "m-123", "SanDisk")
        val m = DiskMatcher.match(ref, listOf(phone, other, sandisk)) { if (it == sandisk) "m-123" else null }
        assertEquals(DiskMatch.Found(sandisk), m)
    }

    @Test fun findsDiskByUuidAndSize() {
        val ref = DiskRef("1a2b-3c4d", 64_000_000_000, "", "SanDisk")
        assertEquals(DiskMatch.Found(sandisk), DiskMatcher.match(ref, listOf(phone, sandisk)) { null })
    }

    @Test fun sameUuidButOtherSizeIsAnotherCard() {
        val ref = DiskRef("1A2B-3C4D", 256_000_000_000, "", "SanDisk")
        assertEquals(DiskMatch.Other(sandisk), DiskMatcher.match(ref, listOf(phone, sandisk)) { null })
    }

    @Test fun sameUuidButOtherMarkerIsAnotherCard() {
        val ref = DiskRef("1A2B-3C4D", 64_000_000_000, "m-original", "SanDisk")
        assertEquals(DiskMatch.Other(sandisk), DiskMatcher.match(ref, listOf(sandisk)) { "m-annan" })
    }

    @Test fun formattedCardWithoutMarkerIsAnotherCard() {
        val ref = DiskRef("1A2B-3C4D", 64_000_000_000, "m-original", "SanDisk")
        assertEquals(DiskMatch.Other(sandisk), DiskMatcher.match(ref, listOf(sandisk)) { null })
    }

    @Test fun otherCardOrMissing() {
        val ref = DiskRef("1A2B-3C4D", 64_000_000_000, "m-1", "SanDisk")
        assertEquals(DiskMatch.Other(other), DiskMatcher.match(ref, listOf(phone, other)) { null })
        assertEquals("telefonens minne räknas inte", DiskMatch.Missing, DiskMatcher.match(ref, listOf(phone)) { null })
        assertEquals(DiskMatch.Missing, DiskMatcher.match(ref, emptyList()) { null })
    }

    @Test fun markerFileIsCreatedOnceAndRead() {
        val dir = tmp.newFolder("usb")
        val d = Disk(dir.path, "AAAA-BBBB", "USB", 1000, 500, removable = true)
        val first = Disks.ensureMarker(d)
        assertTrue(first.isNotEmpty())
        assertEquals(first, Disks.ensureMarker(d))
        assertEquals(first, Disks.readMarker(d))
        val ref = Disks.refFor(d)
        assertEquals(DiskRef("AAAA-BBBB", 1000, first, "USB"), ref)
        assertTrue(ref.isSet)
        assertFalse(DiskRef("", 0, "", "").isSet)
    }

    @Test fun diskForPicksLongestPath() {
        assertEquals(sandisk, Disks.diskFor(listOf(phone, sandisk), "/storage/1A2B-3C4D/Backup/DCIM"))
        assertEquals(phone, Disks.diskFor(listOf(phone, sandisk), "/storage/emulated/0/DCIM"))
        assertEquals(null, Disks.diskFor(listOf(phone), "/data/x"))
    }

    @Test fun scheduleWithMinutes() {
        val now = Calendar.getInstance().apply { set(2026, Calendar.DECEMBER, 7, 13, 44, 0); set(Calendar.MILLISECOND, 0) }.timeInMillis
        val a = Calendar.getInstance().apply { timeInMillis = Schedule.next(Repeat.DAILY, 13, 1, now, minute = 50)!! }
        assertEquals(7, a.get(Calendar.DAY_OF_MONTH)); assertEquals(13, a.get(Calendar.HOUR_OF_DAY)); assertEquals(50, a.get(Calendar.MINUTE))
        val b = Calendar.getInstance().apply { timeInMillis = Schedule.next(Repeat.DAILY, 13, 1, now, minute = 30)!! }
        assertEquals(8, b.get(Calendar.DAY_OF_MONTH)); assertEquals(30, b.get(Calendar.MINUTE))
        val job = BackupJob(name = "x", source = "/s", targetPath = "/t", repeat = Repeat.WEEKLY, hour = 22, minute = 15, day = Calendar.FRIDAY)
        val c = Calendar.getInstance().apply { timeInMillis = Schedule.next(job, now)!! }
        assertEquals(Calendar.FRIDAY, c.get(Calendar.DAY_OF_WEEK)); assertEquals(22, c.get(Calendar.HOUR_OF_DAY)); assertEquals(15, c.get(Calendar.MINUTE))
    }

    @Test fun targetsShowPhoneDisksAndNetworks() {
        val nas = RemoteConn("n1", "NAS", Proto.SFTP, "nas.local")
        val drive = RemoteConn("g1", "Mitt Drive", Proto.GDRIVE, "a@b")
        val off = BackupTargets.available(listOf(phone, sandisk), listOf(nas, drive), driveOn = false, phoneLabel = "Telefonen") { "fritt" }
        assertEquals(listOf("phone", "disk:1A2B-3C4D", "conn:n1"), off.map { it.key })
        assertEquals("/storage/1A2B-3C4D/Backup", off[1].path)
        val on = BackupTargets.available(listOf(phone, sandisk), listOf(nas, drive), driveOn = true, phoneLabel = "Telefonen") { "fritt" }
        assertEquals(listOf("phone", "disk:1A2B-3C4D", "conn:n1", "conn:g1"), on.map { it.key })
    }

    @Test fun oneJobPerTargetWithOwnTime() {
        val nas = RemoteConn("n1", "NAS", Proto.SFTP, "nas.local")
        val t = BackupTargets.available(listOf(phone, sandisk), listOf(nas), false, "Telefonen") { "" }
        t[1].apply { checked = true; path = "/storage/1A2B-3C4D/Säkert/DCIM"; repeat = Repeat.DAILY; hour = 3; minute = 30 }
        t[2].apply { checked = true; path = "/Milaffat/Backup/"; repeat = Repeat.WEEKLY; hour = 22; minute = 5; day = Calendar.SATURDAY }
        val ref = DiskRef("1A2B-3C4D", 64_000_000_000, "m", "SanDisk")
        val jobs = BackupTargets.jobs(null, File("/storage/emulated/0/DCIM"), t, BackupMode.COPY_NEW, 30, "ignoreras") { ref }
        assertEquals(2, jobs.size)
        assertTrue("egna id", jobs[0].id != jobs[1].id)
        val disk = jobs[0]
        assertEquals("DCIM → SanDisk/DCIM", disk.name)
        assertEquals(ref, disk.disk); assertEquals("Säkert/DCIM", disk.diskRel); assertTrue(disk.onDisk)
        assertEquals(3, disk.hour); assertEquals(30, disk.minute); assertEquals(30, disk.keepDays)
        val net = jobs[1]
        assertEquals("n1", net.connId); assertEquals("Milaffat/Backup", net.targetPath)
        assertEquals(Repeat.WEEKLY, net.repeat); assertEquals(Calendar.SATURDAY, net.day); assertEquals(5, net.minute)
        assertEquals("inga versioner på nätverk", 0, net.keepDays); assertFalse(net.onDisk)
    }

    @Test fun singleTargetKeepsGivenName() {
        val t = BackupTargets.available(listOf(phone), emptyList(), false, "Telefonen") { "" }
        t[0].checked = true
        val jobs = BackupTargets.jobs(null, File("/s/DCIM"), t, BackupMode.MIRROR, 7, " Mitt jobb ") { error("ingen disk") }
        assertEquals("Mitt jobb", jobs.single().name)
        assertFalse(jobs.single().onDisk)
        assertEquals(BackupMode.MIRROR, jobs.single().mode)
    }

    @Test fun relOnDisk() {
        assertEquals("", BackupTargets.relOnDisk("/storage/X", "/storage/X/"))
        assertEquals("Backup/DCIM", BackupTargets.relOnDisk("/storage/X", "/storage/X/Backup/DCIM"))
    }
}
