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
import app.milaffat.net.Proto
import app.milaffat.net.RemoteConn
import org.junit.After
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith

/** Google Drive är av från början, syns under Nätverk först när den slås på i Inställningar. */
@RunWith(AndroidJUnit4::class)
class DriveSettingTest {
    @get:Rule val rule = createEmptyComposeRule()
    private val ctx: Context get() = ApplicationProvider.getApplicationContext()
    private fun s(id: Int) = ctx.getString(id)
    private lateinit var scenario: ActivityScenario<MainActivity>

    @Before fun setup() {
        TestSupport.grantPermissions()
        ConnStore.conns.value.forEach { ConnStore.delete(it.id) }
        Settings.update { AppSettings(rememberLocation = false, backTwice = false) }
        scenario = ActivityScenario.launch(MainActivity::class.java)
        rule.waitForText(s(R.string.active_panel), timeout = 15_000)
    }

    @After fun teardown() {
        scenario.close()
        ConnStore.conns.value.forEach { ConnStore.delete(it.id) }
        Settings.update { it.copy(googleDrive = false) }
    }

    private fun openAddDialog() {
        rule.onNode(hasText(s(R.string.net_short)) and hasAnyAncestor(hasTestTag("toolbar"))).performScrollTo().performClick()
        rule.waitUntil(10_000) { rule.onAllNodes(hasTestTag("net_add")).fetchSemanticsNodes().isNotEmpty() }
        rule.onNodeWithTag("net_add").performClick()
        rule.onNodeWithTag("f_type").performClick()
    }

    private fun back() { scenario.onActivity { it.onBackPressedDispatcher.onBackPressed() }; rule.waitForIdle() }

    @Test fun offByDefaultThenOn() {
        // Av från början
        assertFalse(AppSettings().googleDrive)
        assertFalse(Settings.state.value.googleDrive)
        openAddDialog()
        rule.waitForText("SFTP")
        assertTrue(rule.onAllNodes(hasText("Google Drive") and hasClickAction()).fetchSemanticsNodes().isEmpty())
        rule.onNode(hasText("SFTP") and hasClickAction()).performClick()
        rule.onNode(hasText(s(R.string.action_cancel), ignoreCase = true) and hasClickAction()).performClick()
        // En sparad Drive-anslutning syns inte heller
        ConnStore.save(RemoteConn("t-drive", "Min Drive", Proto.GDRIVE, "test@example.com", user = "test@example.com"))
        rule.waitForIdle()
        assertTrue(rule.onAllNodes(hasText("Min Drive")).fetchSemanticsNodes().isEmpty())
        back()
        rule.waitForText(s(R.string.active_panel))

        // Slå på i Inställningar
        rule.onNodeWithContentDescription(s(R.string.action_more)).performClick()
        rule.onNodeWithText(s(R.string.action_settings), ignoreCase = true).performClick()
        rule.waitForText(s(R.string.settings_title))
        rule.onNodeWithText(s(R.string.settings_gdrive)).performScrollTo().performClick()
        rule.waitUntil(5_000) { Settings.state.value.googleDrive }
        shot(rule, "90-installningar-google-drive")
        back()
        rule.waitForText(s(R.string.active_panel))

        rule.onNode(hasText(s(R.string.net_short)) and hasAnyAncestor(hasTestTag("toolbar"))).performScrollTo().performClick()
        rule.waitForText("Min Drive")
        rule.onNodeWithTag("net_add").performClick()
        rule.onNodeWithTag("f_type").performClick()
        rule.onNode(hasText("Google Drive") and hasClickAction()).performClick()
        rule.waitUntil(5_000) { rule.onAllNodes(hasTestTag("f_google")).fetchSemanticsNodes().isNotEmpty() }
        assertTrue(rule.onAllNodes(hasTestTag("f_host")).fetchSemanticsNodes().isEmpty())
        shot(rule, "91-ny-google-drive")
    }

    /** Drive-kortet under Nätverk: "Slå på" när Drive är av, "Lägg till" öppnar inloggningen, och "Tillagd" när det finns. */
    @Test fun driveCardOnNetwork() {
        rule.onNode(hasText(s(R.string.net_short)) and hasAnyAncestor(hasTestTag("toolbar"))).performScrollTo().performClick()
        rule.waitUntil(10_000) { rule.onAllNodes(hasTestTag("net_drive_enable")).fetchSemanticsNodes().isNotEmpty() }
        rule.waitForText(s(R.string.net_drive_off))
        assertTrue("gamla texten är borta", rule.onAllNodes(hasText("senare version", substring = true)).fetchSemanticsNodes().isEmpty())
        shot(rule, "92-drive-kort-av")
        rule.onNodeWithTag("net_drive_enable").performScrollTo().performClick()
        rule.waitUntil(5_000) { Settings.state.value.googleDrive }
        rule.waitForText(s(R.string.net_drive_none))
        rule.onNodeWithTag("net_drive_add").performScrollTo().performClick()
        // Dialogen öppnas direkt med Google Drive valt
        rule.waitUntil(5_000) { rule.onAllNodes(hasTestTag("f_google")).fetchSemanticsNodes().isNotEmpty() }
        assertTrue(rule.onAllNodes(hasTestTag("f_host")).fetchSemanticsNodes().isEmpty())
        shot(rule, "93-drive-kort-lagg-till")
        rule.onNode(hasText(s(R.string.action_cancel), ignoreCase = true) and hasClickAction()).performClick()
        ConnStore.save(RemoteConn("t-drive2", "Drive Test", Proto.GDRIVE, "test@example.com", user = "test@example.com"))
        rule.waitForText(s(R.string.net_drive_ready))
        rule.waitForText("Drive Test")
        assertTrue(rule.onAllNodes(hasTestTag("net_drive_add")).fetchSemanticsNodes().isEmpty())
        shot(rule, "94-drive-kort-tillagd")
    }
}
