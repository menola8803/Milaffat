package app.milaffat

import android.app.NotificationManager
import android.content.Context
import android.os.Environment
import androidx.compose.ui.test.*
import androidx.compose.ui.test.junit4.createEmptyComposeRule
import androidx.test.core.app.ActivityScenario
import androidx.test.core.app.ApplicationProvider
import androidx.test.ext.junit.runners.AndroidJUnit4
import app.milaffat.TestSupport.waitForText
import app.milaffat.backup.BackupAlerts
import app.milaffat.backup.BackupStore
import app.milaffat.backup.Disk
import app.milaffat.backup.Disks
import app.milaffat.data.AppSettings
import app.milaffat.data.Settings
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import java.io.File

/**
 * Backup till en USB/OTG-disk. Diskarna är mappar som appen ser som löstagbara diskar
 * (Disks.override): koppla ur, sätt i ett annat kort, sätt tillbaka originalet, använd det nya kortet.
 */
@RunWith(AndroidJUnit4::class)
class BackupDiskUiTest {
    @get:Rule val rule = createEmptyComposeRule()
    private val ctx: Context get() = ApplicationProvider.getApplicationContext()
    private fun s(id: Int, vararg a: Any) = ctx.getString(id, *a)
    private val root = Environment.getExternalStorageDirectory()
    private val src = File(root, "MilaffatDiskKalla")
    private val usbA = File(root, "MilaffatUSB-A")
    private val usbB = File(root, "MilaffatUSB-B")
    private val phone get() = Disk(root.path, null, "Intern", 64_000_000_000, 10_000_000_000, removable = false)
    private val diskA = Disk(usbA.path, "AAAA-0001", "SanDisk 64 GB", 64_000_000_000, 50_000_000_000, removable = true)
    private val diskB = Disk(usbB.path, "BBBB-0002", "Kingston 32 GB", 32_000_000_000, 20_000_000_000, removable = true)
    private lateinit var scenario: ActivityScenario<MainActivity>
    private val name = "Till USB"

    @Before fun setup() {
        TestSupport.grantPermissions()
        clean()
        listOf(usbA, usbB).forEach { it.mkdirs() }
        File(src, "bilder").mkdirs()
        File(src, "bilder/sol.jpg").writeBytes(ByteArray(50_000) { (it % 5).toByte() })
        File(src, "lista.txt").writeText("Hej")
        Disks.override = { listOf(phone, diskA) }
        Settings.update { AppSettings(rememberLocation = false, backTwice = false) }
        scenario = ActivityScenario.launch(MainActivity::class.java)
        rule.waitForText(s(R.string.active_panel), timeout = 15_000)
        rule.onNode(hasText(s(R.string.bk_short)) and hasAnyAncestor(hasTestTag("toolbar"))).performScrollTo().performClick()
        waitTag("bk_empty")
    }

    private fun clean() {
        listOf(src, usbA, usbB).forEach { it.deleteRecursively() }
        BackupStore.jobs.value.forEach { BackupStore.delete(it.id) }
    }

    @After fun teardown() {
        scenario.close()
        Disks.override = null
        BackupStore.jobs.value.forEach { BackupAlerts.cancel(ctx, it) }
        clean()
    }

    private fun has(tag: String) = rule.onAllNodes(hasTestTag(tag)).fetchSemanticsNodes().isNotEmpty()
    private fun waitTag(tag: String, t: Long = 15_000) = rule.waitUntil(t) { has(tag) }
    private fun job() = BackupStore.jobs.value.first { it.name == name }
    private fun notifications() = ctx.getSystemService(NotificationManager::class.java).activeNotifications.toList()

    private fun run(until: () -> Boolean) {
        val before = BackupStore.runsFor(job().id).size
        rule.onNodeWithTag("bk_run").performClick()
        rule.waitUntil(30_000) { BackupStore.runsFor(job().id).size > before && until() }
    }

    @Test fun diskMissingOtherAndBack() {
        // Disken syns som mål automatiskt
        rule.onNodeWithTag("bk_add").performClick()
        waitTag("bk_target_disk:AAAA-0001")
        rule.onNodeWithTag("bk_source").performTextReplacement(src.path)
        rule.onNodeWithTag("bk_check_phone").performClick()
        rule.onNodeWithTag("bk_check_disk:AAAA-0001").performScrollTo().performClick()
        rule.onNodeWithTag("bk_tpath_disk:AAAA-0001").assert(hasText(File(usbA, "Backup").path))
        rule.onNodeWithTag("bk_when_disk:AAAA-0001").performScrollTo().performClick()
        waitTag("bk_time_dialog")
        rule.onNodeWithTag("bk_rep_manual").performClick()
        rule.onNodeWithTag("bk_time_ok").performClick()
        rule.onNodeWithTag("bk_name").performScrollTo().performTextInput(name)
        TestSupport.shot(rule, "80-backup-till-usb")
        rule.onNodeWithTag("bk_save").performClick()
        waitTag("bk_job_$name")

        val j = job()
        assertTrue(j.onDisk)
        assertEquals("AAAA-0001", j.disk.uuid)
        assertEquals("Backup", j.diskRel)
        assertEquals("disken får en märkfil", j.disk.marker, File(usbA, Disks.MARKER).readText().trim())

        // Kör till disken
        run { File(usbA, "Backup/bilder/sol.jpg").length() == 50_000L }
        assertNull(job().lastError)

        // Koppla ur: varning i listan, och körningen stoppas med en notis
        Disks.override = { listOf(phone) }
        waitTag("bk_disk_missing_$name")
        rule.waitForText(s(R.string.bk_disk_waiting, diskA.label))
        File(src, "ny.txt").writeText("ny")
        run { job().missed }
        assertTrue(job().lastError!!.contains(diskA.label))
        rule.waitUntil(5_000) { notifications().any { it.notification.channelId == "backup_alerts" } }
        assertFalse("inget skrevs någon annanstans", File(usbA, "Backup/ny.txt").exists())
        TestSupport.shot(rule, "81-disk-saknas")

        // Ett annat kort sitter i: det sägs, och inget kopieras dit
        Disks.override = { listOf(phone, diskB) }
        waitTag("bk_disk_other_$name")
        rule.waitForText(s(R.string.bk_disk_other, diskB.label, diskA.label))
        run { job().lastError?.contains(diskB.label) == true }
        assertFalse(File(usbB, "Backup").exists())
        TestSupport.shot(rule, "82-annat-kort")

        // Originalet tillbaka: backupen dyker upp igen med "Kör nu", och notisen med "Kör nu" visas
        Disks.override = { listOf(phone, diskA) }
        waitTag("bk_disk_back_$name")
        BackupAlerts.onDiskMounted(ctx)
        rule.waitUntil(5_000) {
            notifications().any { n -> n.notification.channelId == "backup_alerts" && n.notification.actions?.any { it.title?.toString() == s(R.string.bk_run_now) } == true }
        }
        TestSupport.shot(rule, "83-disk-tillbaka")
        val before = BackupStore.runsFor(job().id).size
        rule.onNodeWithTag("bk_run_missed_$name").performClick()
        rule.waitUntil(30_000) { BackupStore.runsFor(job().id).size > before && File(usbA, "Backup/ny.txt").exists() }
        rule.waitUntil(5_000) { !job().missed && job().lastError == null }
        rule.waitUntil(5_000) { !has("bk_disk_back_$name") }

        // Använd det andra kortet i stället
        Disks.override = { listOf(phone, diskB) }
        waitTag("bk_use_disk_$name")
        rule.onNodeWithTag("bk_use_disk_$name").performClick()
        rule.waitUntil(5_000) { job().disk.uuid == "BBBB-0002" }
        rule.waitUntil(10_000) { !has("bk_disk_other_$name") }
        run { File(usbB, "Backup/lista.txt").exists() && File(usbB, "Backup/ny.txt").exists() }
        assertNull(job().lastError)
        TestSupport.shot(rule, "84-nytt-kort-anvant")
    }
}
