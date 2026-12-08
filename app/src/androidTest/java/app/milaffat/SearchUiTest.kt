package app.milaffat

import android.content.Context
import android.os.Environment
import androidx.compose.ui.test.*
import androidx.compose.ui.test.junit4.createEmptyComposeRule
import androidx.test.core.app.ActivityScenario
import androidx.test.core.app.ApplicationProvider
import androidx.test.ext.junit.runners.AndroidJUnit4
import app.milaffat.TestSupport.waitForText
import app.milaffat.data.AppSettings
import app.milaffat.data.Settings
import org.junit.After
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import java.io.File

/** Sökning med jokertecken (*.docx), vanlig text, och val mellan öppen mapp och hela lagringen. */
@RunWith(AndroidJUnit4::class)
class SearchUiTest {
    @get:Rule val rule = createEmptyComposeRule()
    private val ctx: Context get() = ApplicationProvider.getApplicationContext()
    private fun s(id: Int, vararg a: Any) = ctx.getString(id, *a)
    private val dir = File(Environment.getExternalStorageDirectory(), "MilaffatSok")
    private val other = File(Environment.getExternalStorageDirectory(), "MilaffatSokAnnan")
    private lateinit var scenario: ActivityScenario<MainActivity>

    @Before fun setup() {
        TestSupport.grantPermissions()
        dir.deleteRecursively(); other.deleteRecursively()
        File(dir, "Jobb/2025").mkdirs()
        File(dir, "Jobb/2025/rapport-sok.docx").writeText("x")
        File(dir, "anteckning-sok.txt").writeText("x")
        File(dir, "Jobb/faktura-sok.PDF").writeText("x")
        other.mkdirs()
        File(other, "langt-bort-sok.docx").writeText("x")
        Settings.update { AppSettings(rememberLocation = false, backTwice = false) }
        scenario = ActivityScenario.launch(MainActivity::class.java)
        rule.waitForText(s(R.string.active_panel), timeout = 15_000)
    }

    @After fun teardown() {
        scenario.close()
        dir.deleteRecursively(); other.deleteRecursively()
    }

    private fun has(text: String) = rule.onAllNodes(hasText(text)).fetchSemanticsNodes().isNotEmpty()

    @Test fun wildcardsAndScope() {
        // Öppna mappen MilaffatSok, så att sökningen gäller den
        rule.onNodeWithTag("tree0").performScrollToNode(hasText("MilaffatSok"))
        rule.onNode(hasText("MilaffatSok") and hasAnyAncestor(hasTestTag("tree0"))).performClick()
        rule.waitForText("anteckning-sok.txt")
        rule.onAllNodesWithContentDescription(s(R.string.action_search))[0].performClick()
        rule.waitUntil(5_000) { rule.onAllNodes(hasTestTag("search_field")).fetchSemanticsNodes().isNotEmpty() }

        rule.onNodeWithTag("search_field").performTextInput("*.docx")
        rule.waitUntil(15_000) { has("rapport-sok.docx") }
        assertTrue(!has("anteckning-sok.txt"))
        assertTrue(!has("langt-bort-sok.docx")) // ligger utanför mappen
        TestSupport.shot(rule, "11b-sok-jokertecken")

        // Hela lagringen hittar även filen i den andra mappen
        rule.onNodeWithTag("search_all").performClick()
        rule.waitUntil(30_000) { has("langt-bort-sok.docx") && has("rapport-sok.docx") }
        TestSupport.shot(rule, "11c-sok-hela-lagringen")

        // PDF med versaler i ändelsen
        rule.onNodeWithTag("search_field").performTextReplacement("*.pdf")
        rule.waitUntil(30_000) { has("faktura-sok.PDF") && !has("rapport-sok.docx") }

        // Stjärna på båda sidor
        rule.onNodeWithTag("search_field").performTextReplacement("*ktura*")
        rule.waitUntil(30_000) { has("faktura-sok.PDF") && !has("anteckning-sok.txt") }

        // Med citattecken, som mobilens tangentbord skriver dem
        rule.onNodeWithTag("search_field").performTextReplacement("“*ktura*”")
        rule.waitUntil(30_000) { has("faktura-sok.PDF") && !has("anteckning-sok.txt") }

        // Vanlig text
        rule.onNodeWithTag("search_field").performTextReplacement("anteckning-sok")
        rule.waitUntil(30_000) { has("anteckning-sok.txt") && !has("rapport-sok.docx") }
    }

    private fun searchShown() = rule.onAllNodes(hasTestTag("search_field")).fetchSemanticsNodes().isNotEmpty()

    @Test fun searchOpensAndClosesThreeWays() {
        fun open() {
            rule.onAllNodesWithContentDescription(s(R.string.action_search))[0].performClick()
            rule.waitUntil(5_000) { searchShown() }
        }
        // 1. Samma knapp högst upp stänger
        open()
        TestSupport.shot(rule, "11d-sok-oppen")
        rule.onNodeWithContentDescription(s(R.string.search_close)).performClick()
        rule.waitUntil(5_000) { !searchShown() }
        rule.waitForText(s(R.string.active_panel))
        // 2. Krysset i sökrutan stänger
        open()
        rule.onNodeWithTag("search_close").performClick()
        rule.waitUntil(5_000) { !searchShown() }
        // 3. Telefonens bakåtknapp stänger, och appen ligger kvar
        open()
        androidx.test.uiautomator.UiDevice.getInstance(androidx.test.platform.app.InstrumentationRegistry.getInstrumentation()).pressBack()
        rule.waitUntil(5_000) { !searchShown() }
        rule.waitForText(s(R.string.active_panel))
        // Sök i listan till höger växlar också
        rule.onNode(hasText(s(R.string.action_search)) and hasAnyAncestor(hasTestTag("toolbar"))).performScrollTo().performClick()
        rule.waitUntil(5_000) { searchShown() }
        rule.onNode(hasText(s(R.string.action_search)) and hasAnyAncestor(hasTestTag("toolbar"))).performScrollTo().performClick()
        rule.waitUntil(5_000) { !searchShown() }
    }
}
