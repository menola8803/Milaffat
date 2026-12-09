package app.milaffat

import android.content.Context
import android.os.Environment
import androidx.compose.ui.test.*
import androidx.compose.ui.test.junit4.createEmptyComposeRule
import androidx.test.core.app.ActivityScenario
import androidx.test.core.app.ApplicationProvider
import androidx.test.ext.junit.runners.AndroidJUnit4
import app.milaffat.TestSupport.waitForText
import app.milaffat.backup.BackupStore
import app.milaffat.backup.LocalTarget
import app.milaffat.backup.Repeat
import app.milaffat.data.AppSettings
import app.milaffat.data.Settings
import app.milaffat.net.ConnStore
import app.milaffat.net.RemoteFs
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import java.io.ByteArrayOutputStream
import java.io.File
import java.util.Calendar

/**
 * Backup: välj mapp för källa och mål, flera mål (telefon och SFTP) med var sin tid,
 * kör jobben, historik per jobb, och återställning med val av vad, version och vart.
 */
@RunWith(AndroidJUnit4::class)
class BackupUiTest {
    @get:Rule val rule = createEmptyComposeRule()
    private val ctx: Context get() = ApplicationProvider.getApplicationContext()
    private fun s(id: Int, vararg a: Any) = ctx.getString(id, *a)
    private val root = Environment.getExternalStorageDirectory()
    private val src = File(root, "MilaffatKamera")
    private val dst = File(root, "MilaffatBackup")
    private val picked = File(root, "MilaffatValdMapp")
    private val sftpKey = "conn:${TestServers.sftp.id}"
    private lateinit var scenario: ActivityScenario<MainActivity>

    @Before fun setup() {
        TestSupport.grantPermissions()
        clean()
        File(src, "2026").mkdirs()
        File(src, "2026/strand.jpg").writeBytes(ByteArray(120_000) { (it % 7).toByte() })
        File(src, "lista.txt").writeText("Solkräm")
        ConnStore.save(TestServers.sftp)
        Settings.update { AppSettings(rememberLocation = false, backTwice = false) }
        scenario = ActivityScenario.launch(MainActivity::class.java)
        rule.waitForText(s(R.string.active_panel), timeout = 15_000)
        rule.onNode(hasText(s(R.string.bk_short)) and hasAnyAncestor(hasTestTag("toolbar"))).performScrollTo().performClick()
        waitTag("bk_empty")
    }

    private fun clean() {
        listOf(src, dst, picked).forEach { it.deleteRecursively() }
        root.listFiles()?.filter { it.name.startsWith("MilaffatKamera återställd") || it.name.startsWith("MilaffatKamera restored") }?.forEach { it.deleteRecursively() }
        BackupStore.jobs.value.forEach { BackupStore.delete(it.id) }
    }

    @After fun teardown() {
        scenario.close()
        clean()
        ConnStore.delete(TestServers.sftp.id)
    }

    private fun has(tag: String) = rule.onAllNodes(hasTestTag(tag)).fetchSemanticsNodes().isNotEmpty()
    private fun waitTag(tag: String, t: Long = 15_000) = rule.waitUntil(t) { has(tag) }
    private fun job(name: String) = BackupStore.jobs.value.first { it.name == name }

    /** Öppna "Ny backup" och skriv källmappen. */
    private fun openEditor() {
        rule.onNodeWithTag("bk_add").performClick()
        waitTag("bk_save")
        waitTag("bk_target_phone")
        rule.onNodeWithTag("bk_source").performTextReplacement(src.path)
    }

    /** Sätt tiden för ett mål till manuell. */
    private fun manual(key: String) {
        rule.onNodeWithTag("bk_when_$key").performScrollTo().performClick()
        waitTag("bk_time_dialog")
        rule.onNodeWithTag("bk_rep_manual").performClick()
        rule.onNodeWithTag("bk_time_ok").performClick()
        rule.waitUntil(5_000) { !has("bk_time_dialog") }
    }

    private fun save(vararg names: String) {
        rule.onNodeWithTag("bk_save").performClick()
        names.forEach { waitTag("bk_job_$it") }
    }

    private fun runExpanded(name: String, t: Long = 60_000, until: () -> Boolean) {
        val before = BackupStore.runsFor(job(name).id).size
        rule.onNodeWithTag("bk_run").performClick()
        rule.waitUntil(t) { BackupStore.runsFor(job(name).id).size > before && until() }
    }

    @Test fun backupToFolderAndSftp() {
        // Källa och mål väljs med "Välj mapp"; målmappen skapas i väljaren
        rule.onNodeWithTag("bk_add").performClick()
        waitTag("bk_target_phone")
        rule.onNodeWithTag("bk_source").performTextReplacement(root.path)
        rule.onNodeWithTag("bk_src_pick").performScrollTo().performClick()
        waitTag("folder_picker")
        rule.onNodeWithTag("picker_list").performScrollToNode(hasTestTag("picker_${src.name}"))
        rule.onNodeWithTag("picker_${src.name}").performClick()
        rule.waitUntil(5_000) { rule.onAllNodes(hasText(src.name, substring = true) and hasTestTag("picker_path")).fetchSemanticsNodes().isNotEmpty() }
        rule.onNodeWithTag("picker_ok").performClick()
        rule.onNodeWithTag("bk_source").assert(hasText(src.path))

        rule.onNodeWithTag("bk_tpick_phone").performScrollTo().performClick()
        waitTag("folder_picker")
        rule.onNodeWithTag("picker_new").performClick()
        waitTag("picker_new_name")
        rule.onNodeWithTag("picker_new_name").performTextInput(dst.name)
        rule.onNodeWithTag("picker_new_ok").performClick()
        rule.waitUntil(5_000) { dst.isDirectory }
        rule.waitUntil(5_000) { rule.onAllNodes(hasText(dst.name, substring = true) and hasTestTag("picker_path")).fetchSemanticsNodes().isNotEmpty() }
        TestSupport.shot(rule, "70a-valj-mapp-for-mal")
        rule.onNodeWithTag("picker_ok").performClick()
        rule.onNodeWithTag("bk_tpath_phone").assert(hasText(dst.path))

        manual("phone")
        rule.onNodeWithTag("bk_name").performScrollTo().performTextInput("Kamera till mapp")
        TestSupport.shot(rule, "70-nytt-backupjobb")
        save("Kamera till mapp")
        rule.waitForText(s(R.string.bk_never))

        runExpanded("Kamera till mapp", 30_000) { File(dst, "2026/strand.jpg").length() == 120_000L && File(dst, "lista.txt").exists() }
        assertEquals("Solkräm", File(dst, "lista.txt").readText())
        rule.waitUntil(15_000) { job("Kamera till mapp").lastRun > 0 }
        rule.waitForText(s(R.string.bk_done_at, "", 2, "").substringBefore(" "), substring = true)
        TestSupport.shot(rule, "71-backup-klar")

        // En ny fil: bara den kopieras nästa gång. Historiken för jobbet visar båda körningarna.
        File(src, "2026/sol.jpg").writeText("sol")
        runExpanded("Kamera till mapp", 30_000) { File(dst, "2026/sol.jpg").exists() }
        assertEquals(1, BackupStore.runsFor(job("Kamera till mapp").id).first().copied)
        waitTag("bk_hist_Kamera till mapp")
        rule.onNodeWithTag("bk_hist_Kamera till mapp").performScrollTo()
        assertEquals(2, rule.onAllNodes(hasTestTag("bk_run_row") and hasAnyAncestor(hasTestTag("bk_hist_Kamera till mapp"))).fetchSemanticsNodes().size)
        TestSupport.shot(rule, "71b-historik-per-jobb")

        // Till SFTP-servern: nätverket syns som mål automatiskt
        val remoteDir = "upload/backup-${System.currentTimeMillis()}"
        openEditor()
        waitTag("bk_target_$sftpKey")
        rule.onNodeWithTag("bk_check_phone").performClick()
        rule.onNodeWithTag("bk_check_$sftpKey").performScrollTo().performClick()
        rule.onNodeWithTag("bk_tpath_$sftpKey").performScrollTo().performTextReplacement(remoteDir)
        manual(sftpKey)
        rule.onNodeWithTag("bk_name").performScrollTo().performTextInput("Kamera till SFTP")
        save("Kamera till SFTP")
        runExpanded("Kamera till SFTP") { job("Kamera till SFTP").lastRun > 0 }
        val j = job("Kamera till SFTP")
        assertEquals(null, j.lastError)
        assertEquals(3, j.lastCopied)
        RemoteFs.connect(TestServers.sftp).use { fs ->
            assertTrue(fs.list("$remoteDir/2026").any { it.name == "strand.jpg" && it.size == 120_000L })
            val out = ByteArrayOutputStream()
            fs.download("$remoteDir/lista.txt", out)
            assertEquals("Solkräm", out.toString("UTF-8"))
        }
        TestSupport.shot(rule, "72-backup-sftp")
    }

    /** Ett nytt jobb till två mål: telefonen kl 03:30 varje dag (skrivet), SFTP lördagar 22:05 (klockan). */
    @Test fun manyTargetsEachWithOwnTime() {
        openEditor()
        waitTag("bk_target_$sftpKey")
        rule.onNodeWithTag("bk_tpath_phone").performTextReplacement(dst.path)
        rule.onNodeWithTag("bk_check_$sftpKey").performScrollTo().performClick()
        waitTag("bk_many")

        // Telefonen: varje dag, tid skriven med tangentbordet
        rule.onNodeWithTag("bk_when_phone").performScrollTo().performClick()
        waitTag("bk_time_dialog")
        rule.onNodeWithTag("bk_rep_daily").performClick()
        waitTag("bk_time_clock")
        TestSupport.shot(rule, "73-klocka")
        rule.onNodeWithTag("bk_time_kbd").performClick()
        rule.waitUntil(5_000) { rule.onAllNodes(hasTestTag("bk_time_input")).fetchSemanticsNodes().isNotEmpty() }
        val fields = rule.onAllNodes(hasSetTextAction() and hasAnyAncestor(hasTestTag("bk_time_input")), useUnmergedTree = true)
        fields[0].performTextReplacement("03")
        fields[1].performTextReplacement("30")
        TestSupport.shot(rule, "74-tid-med-tangentbord")
        rule.onNodeWithTag("bk_time_ok").performClick()
        rule.waitUntil(5_000) { !has("bk_time_dialog") }

        // SFTP: lördagar, tiden 22:05 skriven i klockans fält
        rule.onNodeWithTag("bk_when_$sftpKey").performScrollTo().performClick()
        waitTag("bk_time_dialog")
        rule.onNodeWithTag("bk_rep_weekly").performClick()
        rule.onNodeWithTag("bk_day_${Calendar.SATURDAY}").performScrollTo().performClick()
        rule.onNodeWithTag("bk_time_kbd").performScrollTo().performClick()
        rule.waitUntil(5_000) { rule.onAllNodes(hasTestTag("bk_time_input")).fetchSemanticsNodes().isNotEmpty() }
        val f2 = rule.onAllNodes(hasSetTextAction() and hasAnyAncestor(hasTestTag("bk_time_input")), useUnmergedTree = true)
        f2[0].performTextReplacement("22")
        f2[1].performTextReplacement("05")
        rule.onNodeWithTag("bk_time_ok").performScrollTo().performClick()
        rule.waitUntil(5_000) { !has("bk_time_dialog") }
        rule.waitForText("03:30")
        rule.waitForText("22:05")
        TestSupport.shot(rule, "75-flera-mal-egna-tider")

        rule.onNodeWithTag("bk_save").performClick()
        rule.waitUntil(10_000) { BackupStore.jobs.value.size == 2 }
        val phone = BackupStore.jobs.value.first { !it.isRemote }
        val sftp = BackupStore.jobs.value.first { it.isRemote }
        assertEquals(Repeat.DAILY, phone.repeat); assertEquals(3, phone.hour); assertEquals(30, phone.minute)
        assertEquals(dst.path, phone.targetPath)
        assertEquals(Repeat.WEEKLY, sftp.repeat); assertEquals(Calendar.SATURDAY, sftp.day); assertEquals(22, sftp.hour); assertEquals(5, sftp.minute)
        assertEquals(TestServers.sftp.id, sftp.connId)
        // Båda syns i listan med sin nästa körning
        waitTag("bk_job_${phone.name}"); waitTag("bk_job_${sftp.name}")
        rule.waitForText(s(R.string.bk_daily_at, "03:30"), substring = true)
        TestSupport.shot(rule, "76-tva-jobb")
    }

    /** Återställ: en raderad fil till ursprunglig plats, och en äldre version till en ny mapp. */
    @Test fun restoreWhatAndWhere() {
        openEditor()
        rule.onNodeWithTag("bk_tpath_phone").performTextReplacement(dst.path)
        manual("phone")
        rule.onNodeWithTag("bk_keep_30").performScrollTo().performClick()
        rule.onNodeWithTag("bk_name").performScrollTo().performTextInput("Kamera")
        save("Kamera")
        runExpanded("Kamera", 30_000) { File(dst, "lista.txt").exists() }

        // Ändra filen och kör igen: den gamla versionen sparas
        File(src, "lista.txt").apply { writeText("Solkräm och hatt"); setLastModified(lastModified() + 5_000) }
        runExpanded("Kamera", 30_000) { File(dst, "lista.txt").readText() == "Solkräm och hatt" }
        val stamp = File(dst, LocalTarget.VERSIONS).listFiles()!!.single().name

        // Filen försvinner i källan
        File(src, "lista.txt").delete()
        rule.onNodeWithTag("bk_restore").performScrollTo().performClick()
        waitTag("rs_dialog")
        waitTag("rs_stamp_$stamp")
        waitTag("rs_item_lista.txt")
        rule.onNodeWithTag("rs_check_lista.txt").performClick()
        rule.waitForText(s(R.string.bk_restore_go, 1).uppercase())
        rule.onNodeWithTag("rs_to_orig").performClick()
        TestSupport.shot(rule, "77-aterstall")
        rule.onNodeWithTag("rs_go").performClick()
        waitTag("rs_done")
        rule.waitUntil(10_000) { File(src, "lista.txt").isFile }
        assertEquals("Solkräm och hatt", File(src, "lista.txt").readText())

        // Äldre version till en ny mapp
        rule.onNodeWithTag("rs_ver_lista.txt").performClick()
        waitTag("rs_ver_$stamp")
        rule.onNodeWithTag("rs_ver_$stamp").performClick()
        rule.onNodeWithTag("rs_to_new").performClick()
        rule.onNodeWithTag("rs_overwrite").performScrollTo().performClick()
        TestSupport.shot(rule, "78-aterstall-version-ny-mapp")
        rule.onNodeWithTag("rs_go").performClick()
        val newDir = File(root, s(R.string.bk_restored_folder, src.name, java.text.SimpleDateFormat("yyyy-MM-dd", java.util.Locale.ROOT).format(java.util.Date())))
        rule.waitUntil(10_000) { File(newDir, "lista.txt").isFile }
        assertEquals("Solkräm", File(newDir, "lista.txt").readText())
        newDir.deleteRecursively()

        // Bläddra in i en mapp och välj hela mappen
        rule.onNodeWithTag("rs_item_2026").performClick()
        rule.waitForText("/2026")
        waitTag("rs_item_strand.jpg")
        TestSupport.pressBack()
        rule.waitForText("/")
        waitTag("rs_item_2026")
        assertTrue(has("rs_dialog"))
    }
}
