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
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import java.io.File

/**
 * Lås-knappen i raden längst ner: håll inne på en fil och en mapp, tryck Lås, skriv lösenord.
 * Resultatet ska vara en krypterad ZIP, originalen borta, och allt tillbaka med rätt lösenord.
 * Testar också manualen under Inställningar.
 */
@RunWith(AndroidJUnit4::class)
class LockUiTest {
    @get:Rule val rule = createEmptyComposeRule()
    private val ctx: Context get() = ApplicationProvider.getApplicationContext()
    private fun s(id: Int, vararg a: Any) = ctx.getString(id, *a)
    private val dir = File(Environment.getExternalStorageDirectory(), "MilaffatLas")
    private lateinit var scenario: ActivityScenario<MainActivity>
    private val pw = "Kanel-7429!"

    @Before fun setup() {
        TestSupport.grantPermissions()
        dir.deleteRecursively()
        File(dir, "Kvitton").mkdirs()
        File(dir, "pass.txt").writeText("Passnummer 12345")
        File(dir, "Kvitton/ica.txt").writeText("Kvitto ICA 249 kr")
        Settings.update { AppSettings(rememberLocation = false, backTwice = false) }
        scenario = ActivityScenario.launch(MainActivity::class.java)
        rule.waitForText(s(R.string.active_panel), timeout = 15_000)
    }

    @After fun teardown() {
        scenario.close()
        dir.deleteRecursively()
    }

    private fun inTree(name: String) = hasText(name) and hasAnyAncestor(hasTestTag("tree0"))

    @Test fun lockFileAndFolderWithPassword() {
        rule.onNodeWithTag("tree0").performScrollToNode(hasText("MilaffatLas"))
        rule.onNode(inTree("MilaffatLas")).performClick()
        rule.waitForText("pass.txt")
        rule.onNodeWithTag("tree0").performScrollToNode(hasText("pass.txt"))
        rule.onNode(inTree("pass.txt")).performTouchInput { longClick() }
        rule.waitUntil(5_000) { rule.onAllNodes(hasContentDescription(s(R.string.action_clear_selection))).fetchSemanticsNodes().isNotEmpty() }
        // Markera mappen också
        rule.onNodeWithTag("tree0").performScrollToNode(hasText("Kvitton"))
        rule.onNode(inTree("Kvitton")).performTouchInput { longClick() }
        rule.waitForText(s(R.string.selected_count, 2, "").trim().substringBefore("·").trim(), substring = true)
        TestSupport.shot(rule, "55-las-knappen")

        rule.onNodeWithTag("bar_lock").performClick()
        rule.waitUntil(5_000) { rule.onAllNodes(hasTestTag("arc_create")).fetchSemanticsNodes().isNotEmpty() }
        rule.waitForText(s(R.string.lock_title))
        // Lösenord är redan påslaget och ZIP förvalt
        rule.onNodeWithTag("arc_pw").performTextInput(pw)
        rule.onNodeWithTag("arc_pw2").performTextInput(pw)
        rule.waitForText(s(R.string.arc_strong))
        TestSupport.shot(rule, "56-las-med-losenord")
        rule.onNodeWithTag("arc_create").performClick()

        // En krypterad ZIP, originalen borta
        val zips = { dir.listFiles { f -> f.name.endsWith(".zip") }.orEmpty() }
        rule.waitUntil(20_000) { zips().size == 1 && !File(dir, "pass.txt").exists() && !File(dir, "Kvitton").exists() }
        val zip = zips().single()
        assertTrue(Archives.isEncrypted(zip))
        assertFalse(File(dir, "pass.txt").exists())
        // Klartexten finns inte i filen
        assertFalse(String(zip.readBytes(), Charsets.ISO_8859_1).contains("Passnummer"))
        rule.waitForText(zip.name)
        TestSupport.shot(rule, "57-last-zip")
        rule.onAllNodesWithContentDescription(s(R.string.action_clear_selection)).fetchSemanticsNodes().let {
            if (it.isNotEmpty()) rule.onNodeWithContentDescription(s(R.string.action_clear_selection)).performClick()
        }

        // Öppna med fel och sedan rätt lösenord
        rule.onNodeWithTag("tree0").performScrollToNode(hasText(zip.name))
        rule.onNode(inTree(zip.name)).performClick()
        rule.onNode(hasText(s(R.string.unpack_here)) and hasAnyAncestor(isDialog())).performClick()
        rule.waitForText(s(R.string.arc_need_password), timeout = 10_000)
        rule.onNodeWithTag("arc_unlock_pw").performTextInput("fel")
        rule.onNodeWithTag("arc_unlock").performClick()
        rule.waitForText(s(R.string.arc_wrong_password), timeout = 10_000)
        rule.onNodeWithTag("arc_unlock_pw").performTextReplacement(pw)
        rule.onNodeWithTag("arc_unlock").performClick()
        val outDir = File(dir, zip.nameWithoutExtension)
        rule.waitUntil(15_000) {
            File(outDir, "pass.txt").length() == "Passnummer 12345".length.toLong() &&
                File(outDir, "Kvitton/ica.txt").length() == "Kvitto ICA 249 kr".length.toLong()
        }
        assertEquals("Passnummer 12345", File(outDir, "pass.txt").readText())
        assertEquals("Kvitto ICA 249 kr", File(outDir, "Kvitton/ica.txt").readText())
    }

    @Test fun manualInSettings() {
        rule.onNodeWithContentDescription(s(R.string.action_more)).performClick()
        rule.onNodeWithText(s(R.string.action_settings), ignoreCase = true).performClick()
        rule.waitForText(s(R.string.settings_title))
        rule.onNodeWithText(s(R.string.manual_title)).performScrollTo().performClick()
        val titles = ctx.resources.getStringArray(R.array.manual_titles)
        val bodies = ctx.resources.getStringArray(R.array.manual_bodies)
        assertEquals(titles.size, bodies.size)
        rule.waitForText(titles.first())
        TestSupport.shot(rule, "58-manual")
        // Varje avsnitt finns och går att skrolla till
        titles.forEach { t -> rule.onNodeWithTag("manual").performScrollToNode(hasText(t)) }
        rule.waitForText(titles.last())
        // Alla tre språk har lika många avsnitt
        for (lang in listOf("sv", "en", "ar")) {
            val conf = android.content.res.Configuration(ctx.resources.configuration).apply { setLocale(java.util.Locale(lang)) }
            val r = ctx.createConfigurationContext(conf).resources
            assertEquals(lang, titles.size, r.getStringArray(R.array.manual_titles).size)
            assertEquals(lang, titles.size, r.getStringArray(R.array.manual_bodies).size)
        }
    }
}
