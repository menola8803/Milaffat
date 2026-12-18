package app.milaffat

import android.app.Instrumentation
import android.content.Intent
import androidx.compose.ui.test.*
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import app.milaffat.TestSupport.waitForText
import app.milaffat.fs.AppTarget
import app.milaffat.fs.OpenWith
import app.milaffat.fs.OpenWithChoice
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import java.io.File

/**
 * Inställningar → Öppna filer med: välj en annan app för .txt, filen öppnas i den,
 * "Fråga varje gång" med "Använd alltid", avinstallerad app ger frågan, och Återställ allt.
 * Den andra appen är testets egen TestViewerActivity; starten fångas så att den inte körs.
 */
@RunWith(AndroidJUnit4::class)
class OpenWithUiTest : UiTestBase("MilaffatOppnaMed") {
    private val inst = InstrumentationRegistry.getInstrumentation()
    private val testPkg get() = inst.context.packageName
    private var monitor: Instrumentation.ActivityMonitor? = null

    @After fun cleanup() {
        monitor?.let { inst.removeMonitor(it) }
        OpenWith.reset()
    }

    private fun intercept(): Instrumentation.ActivityMonitor =
        inst.addMonitor(TestViewerActivity::class.java.name, Instrumentation.ActivityResult(0, Intent()), true).also { monitor = it }

    private fun openSettingsList() {
        rule.onNodeWithContentDescription(s(R.string.action_more)).performClick()
        rule.onNodeWithText(s(R.string.action_settings), ignoreCase = true).performClick()
        rule.waitForText(s(R.string.settings_title))
        rule.onNodeWithTag("settings_open_with").performScrollTo().performClick()
        waitTag("ow_list")
    }

    @Test fun chooseAppPerType() {
        OpenWith.reset()
        start { File(it, "anteckning.txt").writeText("Hej från testet") }

        // Välj testappen för .txt i Inställningar
        openSettingsList()
        rule.onNodeWithTag("ow_val_txt", useUnmergedTree = true).assertTextEquals(s(R.string.ow_default))
        rule.onNodeWithTag("ow_txt").performScrollTo().performClick()
        waitTag("ow_dialog")
        waitTag("ow_opt_$testPkg", timeout = 15_000)
        assertTrue("Milaffat kan visa text", rule.onAllNodes(hasTestTag("ow_opt_milaffat")).fetchSemanticsNodes().isNotEmpty())
        TestSupport.shot(rule, "95-oppna-med-val")
        rule.onNodeWithTag("ow_opt_$testPkg").performClick()
        rule.waitUntil(5_000) { OpenWith.get("txt") is OpenWithChoice.App }
        rule.onNodeWithTag("ow_val_txt", useUnmergedTree = true).assertTextEquals("Testvisare")
        TestSupport.shot(rule, "96-oppna-filer-med")
        back(); back()
        rule.waitForText(s(R.string.active_panel))

        // Filen öppnas i testappen, inte i Milaffats textvisare
        val m = intercept()
        openFolder()
        tapFile("anteckning.txt")
        rule.waitUntil(10_000) { m.hits >= 1 }
        assertEquals(1, m.hits)

        // Fråga varje gång: välj Milaffat och "Använd alltid"
        OpenWith.set("txt", OpenWithChoice.Ask)
        tapFile("anteckning.txt")
        waitTag("ow_picker")
        waitTag("ow_pick_$testPkg", timeout = 15_000)
        rule.onNodeWithTag("ow_always").performClick()
        TestSupport.shot(rule, "97-fraga-anvand-alltid")
        rule.onNodeWithTag("ow_pick_milaffat").performClick()
        rule.waitForText("Hej från testet", substring = true, timeout = 10_000)
        assertEquals(OpenWithChoice.Milaffat, OpenWith.get("txt"))
        assertEquals("testappen startades inte", 1, m.hits)
        back()

        // En app som har avinstallerats: Milaffat frågar i stället
        OpenWith.set("txt", OpenWithChoice.App(AppTarget("com.example.borta", "com.example.borta.Visa", "Borta")))
        tapFile("anteckning.txt")
        waitTag("ow_picker")
        // Välj testappen härifrån och spara valet
        waitTag("ow_pick_$testPkg", timeout = 15_000)
        rule.onNodeWithTag("ow_always").performClick()
        rule.onNodeWithTag("ow_pick_$testPkg").performClick()
        rule.waitUntil(10_000) { m.hits >= 2 }
        rule.waitUntil(5_000) { (OpenWith.get("txt") as? OpenWithChoice.App)?.app?.pkg == testPkg }

        // Återställ allt
        openSettingsList()
        rule.onNodeWithTag("ow_val_txt", useUnmergedTree = true).assertTextEquals("Testvisare")
        rule.onNodeWithTag("ow_reset").performScrollTo().performClick()
        rule.waitUntil(5_000) { OpenWith.state.value.isEmpty() }
        rule.onNodeWithTag("ow_val_txt", useUnmergedTree = true).assertTextEquals(s(R.string.ow_default))
    }
}
