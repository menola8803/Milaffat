package app.milaffat

import androidx.compose.ui.test.*
import app.milaffat.TestSupport.waitForText
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.File

/** Ny mapp: "Ny" först i sidomenyn, "Ny mapp" i nedre fältet, mapp i mapp i flera nivåer, och dialogen i Milaffats stil. */
class NewFolderUiTest : UiTestBase("MilaffatNyMapp") {

    private fun waitFile(f: File) = rule.waitUntil(10_000) { f.isDirectory }

    private fun typeAndCreate(name: String) {
        waitTag("name_dialog_field")
        rule.onNodeWithTag("name_dialog_field").performTextReplacement(name)
        rule.onNode(hasText(s(R.string.action_create), ignoreCase = true) and hasClickAction() and hasAnyAncestor(isDialog())).performClick()
        rule.waitForIdle()
    }

    @Test fun newIsFirstInSideMenu() {
        start { File(it, "Alif").mkdirs() }
        waitTag("tool_new")
        val newTop = rule.onNodeWithTag("tool_new").fetchSemanticsNode().boundsInRoot.top
        val upTop = rule.onNode(hasText(s(R.string.action_up)) and hasAnyAncestor(hasTestTag("toolbar"))).fetchSemanticsNode().boundsInRoot.top
        assertTrue("Ny ska ligga överst ($newTop < $upTop)", newTop < upTop)
    }

    @Test fun folderInFolderSeveralLevels() {
        start { File(it, "Alif").mkdirs(); File(it, "anteckning.txt").writeText("x") }
        openFolder()
        rule.waitForText("Alif")

        // En markerad fil: ingen "Ny mapp" i nedre fältet
        rule.onNodeWithTag("tree0").performScrollToNode(hasText("anteckning.txt"))
        rule.onNode(inTree("anteckning.txt")).performTouchInput { longClick() }
        rule.waitForIdle()
        assertTrue(rule.onAllNodesWithTag("bar_new_folder").fetchSemanticsNodes().isEmpty())
        rule.onNodeWithContentDescription(s(R.string.action_clear_selection)).performClick()
        rule.waitForIdle()

        // Markera mappen Alif och tryck "Ny mapp" längst ner
        rule.onNodeWithTag("tree0").performScrollToNode(hasText("Alif"))
        rule.onNode(inTree("Alif")).performTouchInput { longClick() }
        waitTag("bar_new_folder")
        rule.onNodeWithTag("bar_new_folder").performClick()
        waitTag("name_dialog_where", unmerged = true)
        rule.onNode(hasTestTag("name_dialog_where") and hasText("Alif", substring = true), useUnmergedTree = true).assertExists()
        // Bara mapp från nedre fältet: inget val mellan mapp och fil
        assertTrue(rule.onAllNodesWithTag("new_kind_file").fetchSemanticsNodes().isEmpty())
        waitTag("m_dialog", unmerged = true)
        TestSupport.shot(rule, "100-ny-mapp-i-markerad-mapp")
        typeAndCreate("Niva1")
        val l1 = File(dir, "Alif/Niva1")
        waitFile(l1)
        rule.waitForText("Niva1")

        // Den nya mappen är vald: "Ny" i sidomenyn skapar nästa nivå inuti den
        for (n in 2..3) {
            rule.onNodeWithTag("tool_new").performScrollTo().performClick()
            waitTag("name_dialog_where", unmerged = true)
            rule.onNode(hasTestTag("name_dialog_where") and hasText("Niva${n - 1}", substring = true), useUnmergedTree = true).assertExists()
            rule.onNodeWithTag("new_kind_folder").assertIsSelected()
            if (n == 2) TestSupport.shot(rule, "101-ny-dialog-tema")
            typeAndCreate("Niva$n")
            waitFile(File(dir, "Alif/" + (1..n).joinToString("/") { "Niva$it" }))
            rule.waitForText("Niva$n")
        }
        TestSupport.shot(rule, "102-mapp-i-mapp-tre-nivaer")
    }

    @Test fun newFileFromSideMenu() {
        start { File(it, "Alif").mkdirs() }
        openFolder()
        rule.waitForText("Alif")
        rule.onNodeWithTag("tool_new").performScrollTo().performClick()
        waitTag("new_kind_file")
        rule.onNodeWithTag("new_kind_file").performClick()
        rule.onNodeWithTag("new_kind_file").assertIsSelected()
        typeAndCreate("lista.txt")
        rule.waitUntil(10_000) { File(dir, "lista.txt").isFile }
    }
}
