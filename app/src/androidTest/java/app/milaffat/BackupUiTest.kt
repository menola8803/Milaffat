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

/** Skapa backupjobb till en mapp och till en SFTP-server, kör dem och kontrollera filerna. */
@RunWith(AndroidJUnit4::class)
class BackupUiTest {
    @get:Rule val rule = createEmptyComposeRule()
    private val ctx: Context get() = ApplicationProvider.getApplicationContext()
    private fun s(id: Int, vararg a: Any) = ctx.getString(id, *a)
    private val root = Environment.getExternalStorageDirectory()
    private val src = File(root, "MilaffatKamera")
    private val dst = File(root, "MilaffatBackup")
    private lateinit var scenario: ActivityScenario<MainActivity>

    @Before fun setup() {
        TestSupport.grantPermissions()
        listOf(src, dst).forEach { it.deleteRecursively() }
        File(src, "2026").mkdirs()
        File(src, "2026/strand.jpg").writeBytes(ByteArray(120_000) { (it % 7).toByte() })
        File(src, "lista.txt").writeText("Solkräm")
        BackupStore.jobs.value.forEach { BackupStore.delete(it.id) }
        ConnStore.save(TestServers.sftp)
        Settings.update { AppSettings(rememberLocation = false, backTwice = false) }
        scenario = ActivityScenario.launch(MainActivity::class.java)
        rule.waitForText(s(R.string.active_panel), timeout = 15_000)
    }

    @After fun teardown() {
        scenario.close()
        listOf(src, dst).forEach { it.deleteRecursively() }
        BackupStore.jobs.value.forEach { BackupStore.delete(it.id) }
        ConnStore.delete(TestServers.sftp.id)
    }

    private fun has(tag: String) = rule.onAllNodes(hasTestTag(tag)).fetchSemanticsNodes().isNotEmpty()
    private fun waitTag(tag: String, t: Long = 15_000) = rule.waitUntil(t) { has(tag) }

    private fun newJob(name: String, network: Boolean, remoteDir: String = "") {
        rule.onNodeWithTag("bk_add").performClick()
        waitTag("bk_save")
        rule.onNodeWithTag("bk_source").performTextReplacement(src.path)
        if (network) {
            rule.onNodeWithTag("bk_to_network").performClick()
            rule.onNodeWithTag("bk_conn_${TestServers.sftp.name}").performClick()
            rule.onNodeWithTag("bk_remote_target").performTextReplacement(remoteDir)
        } else {
            rule.onNodeWithTag("bk_target").performTextReplacement(dst.path)
        }
        rule.onNodeWithTag("bk_rep_manual").performScrollTo().performClick()
        rule.onNodeWithTag("bk_name").performScrollTo().performTextInput(name)
        if (!network) TestSupport.shot(rule, "70-nytt-backupjobb")
        rule.onNodeWithTag("bk_save").performClick()
        waitTag("bk_job_$name")
    }

    @Test fun backupToFolderAndSftp() {
        rule.onNode(hasText(s(R.string.bk_short)) and hasAnyAncestor(hasTestTag("toolbar"))).performScrollTo().performClick()
        waitTag("bk_empty")

        // Till en mapp
        newJob("Kamera till mapp", network = false)
        rule.onNodeWithTag("bk_run").performClick()
        rule.waitUntil(30_000) { File(dst, "2026/strand.jpg").length() == 120_000L && File(dst, "lista.txt").exists() }
        assertEquals("Solkräm", File(dst, "lista.txt").readText())
        rule.waitUntil(15_000) { BackupStore.jobs.value.first().lastRun > 0 }
        rule.waitForText(s(R.string.bk_done_at, "", 2, "").substringBefore(" "), substring = true)
        TestSupport.shot(rule, "71-backup-klar")

        // En ny fil: bara den kopieras nästa gång
        File(src, "2026/sol.jpg").writeText("sol")
        rule.onNodeWithTag("bk_run").performClick()
        rule.waitUntil(30_000) { File(dst, "2026/sol.jpg").exists() && BackupStore.runs.value.size >= 2 && BackupStore.runs.value.first().copied == 1 }

        // Till SFTP-servern
        val remoteDir = "upload/backup-${System.currentTimeMillis()}"
        newJob("Kamera till SFTP", network = true, remoteDir = remoteDir)
        rule.onNodeWithTag("bk_run").performClick()
        rule.waitUntil(60_000) { BackupStore.jobs.value.any { it.name == "Kamera till SFTP" && it.lastRun > 0 } }
        val job = BackupStore.jobs.value.first { it.name == "Kamera till SFTP" }
        assertEquals(null, job.lastError)
        assertEquals(3, job.lastCopied)
        RemoteFs.connect(TestServers.sftp).use { fs ->
            assertTrue(fs.list("$remoteDir/2026").any { it.name == "strand.jpg" && it.size == 120_000L })
            val out = ByteArrayOutputStream()
            fs.download("$remoteDir/lista.txt", out)
            assertEquals("Solkräm", out.toString("UTF-8"))
        }
        TestSupport.shot(rule, "72-backup-sftp")
    }
}
