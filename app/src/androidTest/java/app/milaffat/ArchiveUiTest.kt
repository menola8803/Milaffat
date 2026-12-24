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
import app.milaffat.fs.Archives
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import java.io.File

/** Skapa ett lösenordsskyddat ZIP i appen och packa upp det med fel och rätt lösenord. */
@RunWith(AndroidJUnit4::class)
class ArchiveUiTest {
    @get:Rule val rule = createEmptyComposeRule()
    private val ctx: Context get() = ApplicationProvider.getApplicationContext()
    private fun s(id: Int, vararg a: Any) = ctx.getString(id, *a)
    private val dir = File(Environment.getExternalStorageDirectory(), "MilaffatArkiv")
    private lateinit var scenario: ActivityScenario<MainActivity>

    @Before fun setup() {
        TestSupport.grantPermissions()
        dir.deleteRecursively()
        dir.mkdirs()
        File(dir, "deklaration.txt").writeText("Hemliga siffror 2026")
        Settings.update { AppSettings(rememberLocation = false, backTwice = false) }
        scenario = ActivityScenario.launch(MainActivity::class.java)
        rule.waitForText(s(R.string.active_panel), timeout = 15_000)
    }

    @After fun teardown() {
        scenario.close()
        dir.deleteRecursively()
    }

    private fun inTree(name: String) = hasText(name) and hasAnyAncestor(hasTestTag("tree0"))

    private fun waitFile(f: File) = rule.waitUntil(15_000) { f.exists() }

    @Test fun createAndOpenProtectedZip() {
        rule.onNodeWithTag("tree0").performScrollToNode(hasText("MilaffatArkiv"))
        rule.onNode(inTree("MilaffatArkiv")).performClick()
        rule.waitForText("deklaration.txt")
        rule.onNodeWithTag("tree0").performScrollToNode(hasText("deklaration.txt"))
        rule.onNode(inTree("deklaration.txt")).performTouchInput { longClick() }
        rule.waitUntil(5_000) { rule.onAllNodes(hasContentDescription(s(R.string.action_clear_selection))).fetchSemanticsNodes().isNotEmpty() }
        rule.onNode(hasText(s(R.string.action_pack), ignoreCase = true) and hasAnyAncestor(hasTestTag("toolbar"))).performScrollTo().performClick()

        rule.waitUntil(5_000) { rule.onAllNodes(hasTestTag("arc_create")).fetchSemanticsNodes().isNotEmpty() }
        rule.onNodeWithTag("arc_protect").performClick()
        rule.onNodeWithTag("arc_pw").performTextInput("Kanel-7429!")
        rule.onNodeWithTag("arc_pw2").performTextInput("Kanel-7429!")
        rule.waitForText(s(R.string.arc_strong))
        TestSupport.shot(rule, "50-skapa-arkiv-losenord")
        rule.onNodeWithTag("arc_create").performClick()
        val zip = File(dir, "deklaration.zip")
        waitFile(zip)
        rule.waitUntil(10_000) { runCatching { Archives.isEncrypted(zip) }.getOrDefault(false) }
        rule.onNodeWithContentDescription(s(R.string.action_clear_selection)).performClick()

        // Öppna arkivet: lösenord frågas
        rule.onNodeWithTag("tree0").performScrollToNode(hasText("deklaration.zip"))
        rule.onNode(inTree("deklaration.zip")).performClick()
        rule.onNode(hasText(s(R.string.unpack_here)) and hasAnyAncestor(isDialog())).performClick()
        rule.waitForText(s(R.string.arc_need_password), timeout = 10_000)
        rule.onNodeWithTag("arc_unlock_pw").performTextInput("fel")
        rule.onNodeWithTag("arc_unlock").performClick()
        rule.waitForText(s(R.string.arc_wrong_password), timeout = 10_000)
        TestSupport.shot(rule, "51-fel-losenord")
        rule.onNodeWithTag("arc_unlock_pw").performTextReplacement("Kanel-7429!")
        rule.onNodeWithTag("arc_unlock").performClick()
        val out = File(dir, "deklaration/deklaration.txt")
        // Vänta tills filen är helt uppackad, inte bara skapad
        rule.waitUntil(15_000) { out.length() == "Hemliga siffror 2026".length.toLong() }
        assertEquals("Hemliga siffror 2026", out.readText())
        assertTrue(zip.exists())
    }
}
