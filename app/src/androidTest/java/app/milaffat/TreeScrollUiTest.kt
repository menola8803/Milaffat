package app.milaffat

import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.semantics.SemanticsProperties
import androidx.compose.ui.test.*
import androidx.test.ext.junit.runners.AndroidJUnit4
import app.milaffat.TestSupport.waitForText
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import java.io.File
import kotlin.math.abs

/** Skrolla i sidled, rullningslisten och Välj mapp i Dubbletter. */
@RunWith(AndroidJUnit4::class)
class TreeScrollUiTest : UiTestBase("MilaffatSidled") {
    private val longName = "Ett väldigt långt filnamn som inte får plats på skärmen alls 2026 slutversion.docx"

    private fun hRange() = rule.onNodeWithTag("tree_h0").fetchSemanticsNode().config[SemanticsProperties.HorizontalScrollAxisRange]

    @Test fun treeScrollsSidewaysAndCirclesStay() {
        start { d ->
            File(d, longName).writeText("x")
            File(d, "kort.txt").writeText("y")
        }
        openFolder()
        rule.waitForText("kort.txt")
        rule.waitForText(longName) // hela namnet finns för skärmläsare även när det visas kortat
        TestSupport.shot(rule, "81-namn-kortade-i-mitten")
        val range = hRange()
        assertTrue("listan är bredare än skärmen: ${range.maxValue()}", range.maxValue() > 50f)
        assertEquals(0f, range.value())
        val pin = rule.onNodeWithTag("pin_kort.txt", useUnmergedTree = true)
        val before = pin.fetchSemanticsNode().boundsInRoot
        rule.onNodeWithTag("tree_h0").performTouchInput { swipeLeft(startX = right - 40f, endX = left + 40f) }
        rule.waitForIdle()
        Thread.sleep(500)
        assertTrue("skrollad i sidled: ${hRange().value()}", hRange().value() > 50f)
        // Ringen och storleken ligger kvar vid högra kanten
        val after = pin.fetchSemanticsNode().boundsInRoot
        assertTrue("ringen ligger kvar: $before -> $after", abs(after.right - before.right) < 4f)
        TestSupport.shot(rule, "82-skrollad-i-sidled")
        // Ringen går fortfarande att trycka på (markerar filen)
        rule.onNode(hasText("kort.txt") and hasAnyAncestor(hasTestTag("tree0"))).performTouchInput { longClick() }
        rule.waitUntil(5_000) { rule.onAllNodes(hasContentDescription(s(R.string.action_clear_selection))).fetchSemanticsNodes().isNotEmpty() }
    }

    @Test fun scrollbarJumpsInLongList() {
        start { d -> (1..300).forEach { File(d, "fil-%03d.txt".format(it)).writeText("$it") } }
        openFolder()
        rule.waitForText("fil-001.txt")
        val bar = rule.onNodeWithTag("scrollbar0")
        bar.performTouchInput {
            down(Offset(centerX, top + 10f))
            repeat(12) { i -> moveTo(Offset(centerX, top + 10f + (bottom - top - 20f) * (i + 1) / 12f)) }
        }
        // Bubblan visar positionen medan man drar
        waitTag("scrollbar0_bubble", unmerged = true, timeout = 5_000)
        TestSupport.shot(rule, "83-rullningslist-bubbla")
        bar.performTouchInput { up() }
        rule.waitUntil(5_000) { rule.onAllNodes(inTree("fil-300.txt")).fetchSemanticsNodes().isNotEmpty() }
        // Och tillbaka upp
        bar.performTouchInput { swipeUp(startY = bottom - 10f, endY = top + 2f) }
        rule.waitUntil(5_000) { rule.onAllNodes(inTree("fil-001.txt")).fetchSemanticsNodes().isNotEmpty() }
    }

    @Test fun duplicatesInPickedFolder() {
        val bytes = ByteArray(5000) { (it * 13).toByte() }
        start { d ->
            File(d, "Valfri/djup").mkdirs()
            File(d, "Valfri/djup/ett.bin").writeBytes(bytes)
            File(d, "Valfri/djup/tva.bin").writeBytes(bytes)
        }
        ctx.getSharedPreferences("dubbletter", android.content.Context.MODE_PRIVATE).edit().clear().commit()
        rule.onNode(hasText(s(R.string.dup_title)) and hasAnyAncestor(hasTestTag("toolbar"))).performScrollTo().performClick()
        waitTag("dup_pick", timeout = 15_000)
        rule.onNodeWithTag("dup_pick").performClick()
        waitTag("folder_picker")
        rule.onNodeWithTag("picker_list").performScrollToNode(hasTestTag("picker_MilaffatSidled"))
        rule.onNodeWithTag("picker_MilaffatSidled").performClick()
        waitTag("picker_Valfri")
        rule.onNodeWithTag("picker_Valfri").performClick()
        waitTag("picker_djup")
        rule.onNodeWithTag("picker_djup").performClick()
        waitTag("picker_up")
        TestSupport.shot(rule, "84-valj-mapp")
        rule.onNodeWithTag("picker_ok").performClick()
        val a = File(dir, "Valfri/djup/ett.bin").absolutePath
        val b = File(dir, "Valfri/djup/tva.bin").absolutePath
        rule.waitUntil(30_000) {
            rule.onAllNodes(hasTestTag("dup_row_$a") or hasTestTag("dup_row_$b")).fetchSemanticsNodes().isNotEmpty()
        }
        // Mappen sparas bland de senaste
        waitTag("dup_recent_djup")
        val saved = ctx.getSharedPreferences("dubbletter", android.content.Context.MODE_PRIVATE).getString("recent", "")!!
        assertTrue(saved, saved.lines().first() == File(dir, "Valfri/djup").absolutePath)
        TestSupport.shot(rule, "85-dubbletter-vald-mapp")
        TestSupport.pressBack()
    }
}
