package app.milaffat

import android.content.Context
import androidx.compose.ui.test.*
import androidx.compose.ui.test.junit4.createEmptyComposeRule
import androidx.test.core.app.ActivityScenario
import androidx.test.core.app.ApplicationProvider
import androidx.test.ext.junit.runners.AndroidJUnit4
import app.milaffat.TestSupport.shot
import app.milaffat.TestSupport.waitForText
import app.milaffat.data.AppSettings
import app.milaffat.data.Settings
import app.milaffat.net.ConnStore
import app.milaffat.net.RemoteFs
import org.junit.After
import org.junit.Before
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith

/** Lägg till en SFTP-server i appen, testa, spara, bläddra och öppna en textfil från servern. */
@RunWith(AndroidJUnit4::class)
class NetworkUiTest {
    @get:Rule val rule = createEmptyComposeRule()
    private val ctx: Context get() = ApplicationProvider.getApplicationContext()
    private fun s(id: Int, vararg args: Any) = ctx.getString(id, *args)
    private lateinit var scenario: ActivityScenario<MainActivity>
    private val folder = "upload/ui-${System.currentTimeMillis()}"

    @Before fun setup() {
        TestSupport.grantPermissions()
        ConnStore.init(ctx)
        ConnStore.conns.value.forEach { ConnStore.delete(it.id) }
        // Lägg en fil på servern som appen ska öppna
        RemoteFs.connect(TestServers.sftp).use { fs ->
            fs.mkdir(folder)
            val text = "Hej från servern!\nRad två.".toByteArray()
            fs.upload(text.inputStream(), text.size.toLong(), "$folder/hej.txt")
        }
        Settings.update { AppSettings(rememberLocation = false, backTwice = false) }
        scenario = ActivityScenario.launch(MainActivity::class.java)
        rule.waitForText(s(R.string.active_panel), timeout = 15_000)
    }

    @After fun teardown() {
        scenario.close()
        runCatching { RemoteFs.connect(TestServers.sftp).use { it.delete(folder, true) } }
        ConnStore.conns.value.forEach { ConnStore.delete(it.id) }
    }

    private fun back() {
        scenario.onActivity { it.onBackPressedDispatcher.onBackPressed() }
        rule.waitForIdle()
    }

    @Test fun addOpenAndBrowseSftp() {
        rule.onNode(hasText(s(R.string.net_short)) and hasAnyAncestor(hasTestTag("toolbar"))).performScrollTo().performClick()
        rule.waitForText(s(R.string.net_empty))
        shot(rule, "20-natverk-tom")

        rule.onNodeWithTag("net_add").performClick()
        rule.onNodeWithTag("f_type").performClick()
        rule.onNode(hasText("SFTP") and hasClickAction()).performClick()
        rule.onNodeWithTag("f_name").performScrollTo().performTextInput("Jobbdator")
        rule.onNodeWithTag("f_host").performScrollTo().performTextInput(TestServers.HOST)
        rule.onNodeWithTag("f_port").performScrollTo().performTextReplacement("2222")
        rule.onNodeWithTag("f_user").performScrollTo().performTextInput("test")
        rule.onNodeWithTag("f_pass").performScrollTo().performTextInput("pass")
        rule.onNode(hasText(s(R.string.net_test)) and hasClickAction()).performClick()
        rule.waitForText(s(R.string.net_test_ok), timeout = 30_000)
        shot(rule, "21-natverk-ny-anslutning")
        rule.onNode(hasText(s(R.string.net_save), ignoreCase = true) and hasClickAction()).performClick()
        rule.waitForText("SFTP · ${TestServers.HOST}:2222")
        shot(rule, "22-natverk-lista")

        // Öppna och bläddra
        rule.onNodeWithText("Jobbdator").performClick()
        rule.waitUntil(30_000) {
            rule.onAllNodes(hasText("upload") and hasAnyAncestor(hasTestTag("remote_list"))).fetchSemanticsNodes().isNotEmpty()
        }
        rule.onNode(hasText("upload") and hasAnyAncestor(hasTestTag("remote_list"))).performClick()
        val sub = folder.substringAfter('/')
        rule.waitUntil(20_000) { rule.onAllNodes(hasText(sub)).fetchSemanticsNodes().isNotEmpty() }
        rule.onNode(hasText(sub) and hasAnyAncestor(hasTestTag("remote_list"))).performClick()
        rule.waitForText("hej.txt", timeout = 20_000)
        shot(rule, "23-natverk-bladdra")

        // Öppna textfilen i appens egen textvisare
        rule.onNodeWithText("hej.txt").performClick()
        rule.waitForText("Hej från servern!", substring = true, timeout = 20_000)
        shot(rule, "24-natverk-oppna-fil")
        back()
        rule.waitForText("hej.txt", timeout = 10_000)

        // Tillbaka upp och koppla från
        back()
        back()
        rule.waitForText("upload")
        back()
        rule.waitForText("Jobbdator")
        back()
        rule.waitForText(s(R.string.active_panel))
    }
}
