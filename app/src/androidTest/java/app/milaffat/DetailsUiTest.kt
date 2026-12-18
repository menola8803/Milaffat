package app.milaffat

import android.content.Context
import android.os.Environment
import androidx.compose.ui.test.*
import androidx.compose.ui.test.junit4.createEmptyComposeRule
import androidx.test.core.app.ActivityScenario
import androidx.test.core.app.ApplicationProvider
import androidx.test.ext.junit.runners.AndroidJUnit4
import app.milaffat.TestSupport.waitForText
import app.milaffat.TestSupport.waitStable
import app.milaffat.data.AppSettings
import app.milaffat.data.RowHeight
import app.milaffat.data.Settings
import org.junit.After
import org.junit.Before
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import java.io.File

/** Detaljer för en mapp (antal filer och undermappar, filer per undermapp) och för flera markerade. */
@RunWith(AndroidJUnit4::class)
class DetailsUiTest {
    @get:Rule val rule = createEmptyComposeRule()
    private val ctx: Context get() = ApplicationProvider.getApplicationContext()
    private fun s(id: Int, vararg a: Any) = ctx.getString(id, *a)
    private val dir = File(Environment.getExternalStorageDirectory(), "MilaffatDetaljer")
    private lateinit var scenario: ActivityScenario<MainActivity>

    @Before fun setup() {
        TestSupport.grantPermissions()
        dir.deleteRecursively()
        File(dir, "Kvitton/2025").mkdirs()
        File(dir, "Bilder").mkdirs()
        File(dir, "a.txt").writeText("a")
        File(dir, "Kvitton/x.txt").writeText("x")
        File(dir, "Kvitton/2025/jan.txt").writeText("jan")
        File(dir, "Kvitton/2025/feb.txt").writeText("feb")
        File(dir, "Bilder/1.txt").writeText("1")
        // Kompakta rader som på telefonen
        Settings.update { AppSettings(rememberLocation = false, backTwice = false, rowHeight = RowHeight.COMPACT) }
        scenario = ActivityScenario.launch(MainActivity::class.java)
        rule.waitForText(s(R.string.active_panel), timeout = 15_000)
    }

    @After fun teardown() {
        scenario.close()
        dir.deleteRecursively()
    }

    private fun inTree(name: String) = hasText(name) and hasAnyAncestor(hasTestTag("tree0"))
    private fun openDetails() =
        rule.onNode(hasText(s(R.string.action_details), ignoreCase = true) and hasAnyAncestor(hasTestTag("toolbar"))).performScrollTo().performClick()
    private fun counts(folders: Int, files: Int) =
        (if (folders == 1) s(R.string.one_folder) else s(R.string.folders_count, folders)) + " · " +
            (if (files == 1) s(R.string.one_file) else s(R.string.files_count, files))

    @Test fun folderAndMultiDetails() {
        rule.onNodeWithTag("tree0").performScrollToNode(hasText("MilaffatDetaljer"))
        // Kompakt rad visar mappar och filer var för sig
        org.junit.Assert.assertTrue(rule.onAllNodes(hasContentDescription(counts(2, 1))).fetchSemanticsNodes().isNotEmpty())
        // Listan laddar fortfarande när appen just startat: vänta tills raden ligger still innan den markeras
        rule.waitStable(inTree("MilaffatDetaljer"))
        rule.onNode(inTree("MilaffatDetaljer")).performTouchInput { longClick() }
        rule.waitUntil(5_000) { rule.onAllNodes(hasContentDescription(s(R.string.action_clear_selection))).fetchSemanticsNodes().isNotEmpty() }
        openDetails()
        rule.waitUntil(10_000) { rule.onAllNodes(hasTestTag("details")).fetchSemanticsNodes().isNotEmpty() }
        try {
            // Rätt mapp är vald
            rule.waitUntil(5_000) { rule.onAllNodes(hasText("MilaffatDetaljer") and hasAnyAncestor(hasTestTag("details"))).fetchSemanticsNodes().isNotEmpty() }
            rule.waitForText(counts(2, 1))            // direkt i mappen
        } catch (e: Throwable) {
            TestSupport.shot(rule, "45x-detaljer-fel")
            throw e
        }
        rule.waitForText(counts(3, 5))            // totalt: Kvitton, 2025, Bilder · 5 filer
        rule.waitForText(s(R.string.details_per_folder), substring = true)
        rule.waitForText("Kvitton")
        TestSupport.shot(rule, "45-detaljer-mapp")
        rule.onNodeWithText(s(R.string.action_ok), ignoreCase = true).performClick()
        rule.onNodeWithContentDescription(s(R.string.action_clear_selection)).performClick()

        // Två markerade: mappen och en fil i en annan mapp på samma nivå
        rule.onNode(inTree("MilaffatDetaljer")).performClick()
        rule.waitForText("a.txt")
        rule.waitStable(inTree("a.txt"))
        rule.onNode(inTree("a.txt")).performTouchInput { longClick() }
        rule.onNode(inTree("Kvitton")).performTouchInput { longClick() }
        openDetails()
        rule.waitForText(s(R.string.details_selected, 2))
        rule.waitForText(counts(2, 4))            // Kvitton + 2025 · a.txt + 3 i Kvitton
        TestSupport.shot(rule, "46-detaljer-flera")
    }
}
