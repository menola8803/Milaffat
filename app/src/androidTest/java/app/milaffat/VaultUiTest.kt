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
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import java.io.File

/** Skapa valv, flytta in en fil, lås, fel och rätt lösenord, öppna, återställ och radera. */
@RunWith(AndroidJUnit4::class)
class VaultUiTest {
    @get:Rule val rule = createEmptyComposeRule()
    private val ctx: Context get() = ApplicationProvider.getApplicationContext()
    private fun s(id: Int, vararg a: Any) = ctx.getString(id, *a)
    private val dir = File(Environment.getExternalStorageDirectory(), "MilaffatValv")
    private val vaultDir get() = File(ctx.filesDir, "valv")
    private lateinit var scenario: ActivityScenario<MainActivity>
    private val pw = "Kanel-7429!"

    @Before fun setup() {
        TestSupport.grantPermissions()
        dir.deleteRecursively()
        dir.mkdirs()
        vaultDir.deleteRecursively()
        File(dir, "pass.txt").writeText("Passnummer 12345")
        File(dir, "kvitto.txt").writeText("Kvitto")
        Settings.update { AppSettings(rememberLocation = false, backTwice = false) }
        scenario = ActivityScenario.launch(MainActivity::class.java)
        rule.waitForText(s(R.string.active_panel), timeout = 15_000)
    }

    @After fun teardown() {
        scenario.close()
        dir.deleteRecursively()
        vaultDir.deleteRecursively()
    }

    private fun inTree(name: String) = hasText(name) and hasAnyAncestor(hasTestTag("tree0"))
    private fun has(tag: String) = rule.onAllNodes(hasTestTag(tag)).fetchSemanticsNodes().isNotEmpty()
    private fun waitTag(tag: String, t: Long = 15_000) = rule.waitUntil(t) { has(tag) }

    @Test fun vaultFlow() {
        rule.onNodeWithTag("tree0").performScrollToNode(hasText("MilaffatValv"))
        rule.onNode(inTree("MilaffatValv")).performClick()
        rule.waitForText("pass.txt")
        rule.onNodeWithTag("tree0").performScrollToNode(hasText("pass.txt"))
        rule.onNode(inTree("pass.txt")).performTouchInput { longClick() }
        rule.waitUntil(5_000) { rule.onAllNodes(hasContentDescription(s(R.string.action_clear_selection))).fetchSemanticsNodes().isNotEmpty() }
        rule.onNode(hasText(s(R.string.vault_title)) and hasAnyAncestor(hasTestTag("toolbar"))).performScrollTo().performClick()

        // Skapa valvet
        waitTag("vault_create")
        rule.onNodeWithTag("vault_pw").performTextInput(pw)
        rule.onNodeWithTag("vault_pw2").performTextInput(pw)
        rule.waitForText(s(R.string.arc_strong))
        TestSupport.shot(rule, "60-skapa-valv")
        rule.onNodeWithTag("vault_create").performClick()

        // Fråga om att flytta in den markerade filen
        waitTag("vault_move")
        TestSupport.shot(rule, "61-flytta-till-valv")
        rule.onNodeWithTag("vault_move").performClick()
        waitTag("vault_item_pass.txt")
        rule.waitUntil(10_000) { !File(dir, "pass.txt").exists() }
        assertTrue(File(dir, "kvitto.txt").exists())
        // Filen ligger inte i klartext någonstans i valvet
        vaultDir.listFiles()!!.forEach { assertFalse(it.readText(Charsets.ISO_8859_1).contains("Passnummer")) }
        TestSupport.shot(rule, "62-valv-oppet")

        // Lås och lås upp
        rule.onNodeWithTag("vault_lock").performClick()
        waitTag("vault_unlock")
        rule.onNodeWithTag("vault_unlock_pw").performTextInput("fel")
        rule.onNodeWithTag("vault_unlock").performClick()
        waitTag("vault_wrong")
        TestSupport.shot(rule, "63-valv-last")
        rule.onNodeWithTag("vault_unlock_pw").performTextInput(pw)
        rule.onNodeWithTag("vault_unlock").performClick()
        waitTag("vault_item_pass.txt")

        // Öppna i textvisaren och gå tillbaka till valvet
        rule.onNodeWithTag("vault_item_pass.txt").performClick()
        rule.waitForText("Passnummer 12345", substring = true, timeout = 15_000)
        TestSupport.shot(rule, "64-valv-visa-fil")
        scenario.onActivity { it.onBackPressedDispatcher.onBackPressed() }
        waitTag("vault_item_pass.txt")

        // Återställ till samma mapp
        rule.onNodeWithTag("vault_restore_pass.txt").performClick()
        rule.waitUntil(15_000) { File(dir, "pass.txt").exists() }
        assertEquals("Passnummer 12345", File(dir, "pass.txt").readText())
        waitTag("vault_empty")

        // Flytta in igen från filvyn och radera ur valvet
        scenario.onActivity { it.onBackPressedDispatcher.onBackPressed() }
        rule.waitForText(s(R.string.active_panel))
        rule.onNodeWithTag("tree0").performScrollToNode(hasText("kvitto.txt"))
        rule.onNode(inTree("kvitto.txt")).performTouchInput { longClick() }
        rule.waitUntil(5_000) { rule.onAllNodes(hasContentDescription(s(R.string.action_clear_selection))).fetchSemanticsNodes().isNotEmpty() }
        rule.onNode(hasText(s(R.string.vault_title)) and hasAnyAncestor(hasTestTag("toolbar"))).performScrollTo().performClick()
        // Valvet låstes när man gick ut
        waitTag("vault_unlock")
        rule.onNodeWithTag("vault_unlock_pw").performTextInput(pw)
        rule.onNodeWithTag("vault_unlock").performClick()
        waitTag("vault_move")
        rule.onNodeWithTag("vault_move").performClick()
        waitTag("vault_item_kvitto.txt")
        rule.onNodeWithTag("vault_delete_kvitto.txt").performClick()
        waitTag("vault_delete_ok")
        rule.onNodeWithTag("vault_delete_ok").performClick()
        waitTag("vault_empty")
        assertFalse(File(dir, "kvitto.txt").exists())
        assertEquals(listOf("valv.index", "valv.meta"), vaultDir.listFiles()!!.map { it.name }.sorted())
    }
}
