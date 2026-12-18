package app.milaffat

import android.content.Context
import androidx.appcompat.app.AppCompatDelegate
import androidx.compose.ui.test.*
import androidx.compose.ui.test.junit4.createEmptyComposeRule
import androidx.core.os.LocaleListCompat
import androidx.test.core.app.ActivityScenario
import androidx.test.core.app.ApplicationProvider
import androidx.test.ext.junit.runners.AndroidJUnit4
import app.milaffat.TestSupport.shot
import app.milaffat.TestSupport.waitForText
import app.milaffat.data.AppSettings
import app.milaffat.data.Settings
import app.milaffat.data.ThemeMode
import org.junit.After
import org.junit.AfterClass
import org.junit.Before
import org.junit.BeforeClass
import org.junit.FixMethodOrder
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.junit.runners.MethodSorters
import java.io.File

/** Kör appen på riktigt: bläddra, öppna alla visare, filåtgärder, inställningar, språk och WiFi-skärmen. */
@RunWith(AndroidJUnit4::class)
@FixMethodOrder(MethodSorters.NAME_ASCENDING)
class AppFlowTest {
    @get:Rule val rule = createEmptyComposeRule()
    private val ctx: Context get() = ApplicationProvider.getApplicationContext()
    private fun s(id: Int, vararg args: Any) = ctx.getString(id, *args)
    private lateinit var scenario: ActivityScenario<MainActivity>

    companion object {
        @BeforeClass @JvmStatic fun setup() {
            TestSupport.grantPermissions()
            TestSupport.createFiles()
        }

        @AfterClass @JvmStatic fun cleanup() {
            TestSupport.root.deleteRecursively()
            File(TestSupport.root.parentFile, "anteckning.txt").delete()
        }
    }

    @Before fun launch() {
        Settings.update { AppSettings(rememberLocation = false, backTwice = false) }
        scenario = ActivityScenario.launch(MainActivity::class.java)
        rule.waitForText(s(R.string.active_panel), timeout = 15_000)
        rule.waitForText(s(R.string.internal_storage), timeout = 15_000)
    }

    @After fun close() {
        app.milaffat.media.AudioPlayer.close()
        scenario.close()
    }

    private fun back() {
        scenario.onActivity { it.onBackPressedDispatcher.onBackPressed() }
        rule.waitForIdle()
    }

    private fun inTree(name: String) = hasText(name) and hasAnyAncestor(hasTestTag("tree0"))

    private fun openTestFolder() {
        rule.onNodeWithTag("tree0").performScrollToNode(hasText("MilaffatTest"))
        rule.onNode(inTree("MilaffatTest")).performClick()
        rule.waitForText("anteckning.txt")
    }

    private fun tapFile(name: String) {
        rule.onNodeWithTag("tree0").performScrollToNode(hasText(name))
        rule.onNode(inTree(name)).performClick()
    }

    private fun dismissMessages() {
        val bars = rule.onAllNodes(SemanticsMatcher.keyIsDefined(androidx.compose.ui.semantics.SemanticsActions.Dismiss))
        bars.fetchSemanticsNodes().indices.forEach { runCatching { bars[it].performSemanticsAction(androidx.compose.ui.semantics.SemanticsActions.Dismiss) } }
        rule.waitForIdle()
    }

    private fun longPress(name: String) {
        dismissMessages()
        rule.onNodeWithTag("tree0").performScrollToNode(hasText(name))
        rule.onNode(inTree(name)).performTouchInput { longClick() }
        rule.waitForIdle()
        rule.waitUntil(5_000) {
            rule.onAllNodes(hasContentDescription(s(R.string.action_clear_selection))).fetchSemanticsNodes().isNotEmpty()
        }
    }

    private fun toolbar(label: String) {
        rule.onNode(hasText(label) and hasAnyAncestor(hasTestTag("toolbar"))).performScrollTo().performClick()
        rule.waitForIdle()
    }

    private fun dialogButton(label: String) {
        rule.waitUntil(5_000) {
            rule.onAllNodes(hasText(label, ignoreCase = true) and hasClickAction() and hasAnyAncestor(isDialog())).fetchSemanticsNodes().isNotEmpty()
        }
        rule.onNode(hasText(label, ignoreCase = true) and hasClickAction() and hasAnyAncestor(isDialog())).performClick()
        rule.waitForIdle()
    }

    private fun waitFile(f: File, exists: Boolean = true) {
        rule.waitUntil(15_000) { f.exists() == exists }
    }

    @Test fun t1_browseAndOpenEveryViewer() {
        shot(rule, "01-start")
        openTestFolder()
        shot(rule, "02-mapp")

        tapFile("anteckning.txt")
        rule.waitForText("Hej Milaffat", substring = true)
        shot(rule, "03-textredigerare")
        back()

        tapFile("rapport.docx")
        rule.waitForText("Rubrik ett")
        rule.waitForText("Cell B")
        shot(rule, "04-docx")
        back()

        tapFile("dokument.pdf")
        rule.waitForText(s(R.string.viewer_page, 1, 2))
        Thread.sleep(800)
        shot(rule, "05-pdf")
        back()

        tapFile("bild.png")
        rule.waitForText("1 / 1")
        Thread.sleep(500)
        shot(rule, "06-bildvisare")
        back()

        tapFile("ton.wav")
        rule.waitForText(s(R.string.player_music) + " ·", substring = true, timeout = 15_000)
        shot(rule, "07-musikpanel")
        rule.onNodeWithContentDescription(s(R.string.player_close)).performClick()
    }

    @Test fun t2_fileOperations() {
        openTestFolder()
        val root = TestSupport.root

        // Kopiera till andra panelen (intern lagring)
        longPress("anteckning.txt")
        rule.waitForText(s(R.string.selected_count, 1, "").trim().substringBefore("·").trim(), substring = true)
        shot(rule, "08-markerad")
        toolbar(s(R.string.action_copy))
        shot(rule, "09-kopiera-fraga")
        dialogButton(s(R.string.action_copy))
        waitFile(File(root.parentFile, "anteckning.txt"))

        // Ny mapp
        toolbar(s(R.string.action_new))
        rule.onNode(hasSetTextAction() and hasAnyAncestor(isDialog())).performTextReplacement("Testmapp")
        dialogButton(s(R.string.action_create))
        waitFile(File(root, "Testmapp"))
        rule.onNodeWithTag("tree0").performScrollToNode(hasText("MilaffatTest"))
        rule.onNode(inTree("MilaffatTest")).performClick()

        // Byt namn
        longPress("bild.png")
        toolbar(s(R.string.action_rename))
        rule.onNode(hasSetTextAction() and hasAnyAncestor(isDialog())).performTextReplacement("bild2.png")
        dialogButton(s(R.string.action_ok))
        waitFile(File(root, "bild2.png"))
        rule.onNodeWithContentDescription(s(R.string.action_clear_selection)).performClick()
        rule.waitForIdle()

        // Skapa ZIP och packa upp
        longPress("anteckning.txt")
        toolbar(s(R.string.action_pack))
        rule.waitUntil(5_000) { rule.onAllNodes(hasTestTag("arc_create")).fetchSemanticsNodes().isNotEmpty() }
        shot(rule, "10a-skapa-arkiv")
        rule.onNodeWithTag("arc_create").performClick()
        waitFile(File(root, "anteckning.zip"))
        rule.onNodeWithContentDescription(s(R.string.action_clear_selection)).performClick()
        rule.waitForText("anteckning.zip")
        tapFile("anteckning.zip")
        shot(rule, "10-arkiv")
        rule.onNode(hasText(s(R.string.unpack_here)) and hasAnyAncestor(isDialog())).performClick()
        waitFile(File(root, "anteckning/anteckning.txt"))

        // Ta bort
        longPress("bild2.png")
        toolbar(s(R.string.action_delete))
        dialogButton(s(R.string.action_delete))
        waitFile(File(root, "bild2.png"), exists = false)

        // Sök
        rule.onAllNodesWithContentDescription(s(R.string.action_search))[0].performClick()
        rule.onNode(hasSetTextAction()).performTextInput("inne")
        rule.waitForText("inne.txt", timeout = 15_000)
        shot(rule, "11-sok")
    }

    @Test fun t3_settingsThemesAndLanguages() {
        rule.onNodeWithContentDescription(s(R.string.action_more)).performClick()
        rule.onNodeWithText(s(R.string.action_settings), ignoreCase = true).performClick()
        rule.waitForText(s(R.string.settings_title))
        shot(rule, "12-installningar")

        rule.onNodeWithText(s(R.string.about_title)).performScrollTo().performClick()
        rule.waitForText("Shakoor")
        rule.waitForText(s(R.string.update_title))
        shot(rule, "13-om-appen")
        back()
        back()

        scenario.onActivity { Settings.update { it.copy(themeMode = ThemeMode.DARK) } }
        Thread.sleep(1500)
        rule.waitForText(s(R.string.internal_storage), timeout = 15_000)
        shot(rule, "14-natt")
        scenario.onActivity { Settings.update { it.copy(themeMode = ThemeMode.LIGHT) } }
        Thread.sleep(1500)

        scenario.onActivity { AppCompatDelegate.setApplicationLocales(LocaleListCompat.forLanguageTags("ar")) }
        Thread.sleep(1500)
        rule.waitForText("التخزين الداخلي", timeout = 15_000)
        shot(rule, "15-arabiska")
        scenario.onActivity { AppCompatDelegate.setApplicationLocales(LocaleListCompat.forLanguageTags("sv")) }
        Thread.sleep(1500)
        rule.waitForText("Intern lagring", timeout = 15_000)
        shot(rule, "16-svenska")
        scenario.onActivity { AppCompatDelegate.setApplicationLocales(LocaleListCompat.getEmptyLocaleList()) }
        Thread.sleep(1500)
        scenario.onActivity { Settings.update { it.copy(themeMode = ThemeMode.AUTO) } }
        Thread.sleep(1000)
    }

    @Test fun t4_wifiScreen() {
        toolbar(s(R.string.wifi_server))
        rule.waitForText(s(R.string.wifi_off))
        rule.onAllNodes(isToggleable())[0].performClick()
        rule.waitForText(s(R.string.wifi_on), timeout = 15_000)
        rule.waitForText("PIN", substring = true)
        Thread.sleep(500)
        shot(rule, "17-wifi")
        rule.onAllNodes(isToggleable() and isOn())[0].performClick()
        rule.waitForText(s(R.string.wifi_off), timeout = 10_000)
    }
}
