package app.milaffat

import androidx.compose.ui.test.*
import app.milaffat.TestSupport.waitForText
import org.junit.Assert.assertTrue
import org.junit.Test

/** Om appen: ingen GitHub-länk och ingen GitHub-text. */
class AboutUiTest : UiTestBase("MilaffatOm") {
    @Test fun aboutHasNoGitHubLink() {
        start { }
        rule.onNodeWithContentDescription(s(R.string.action_more)).performClick()
        rule.onNodeWithText(s(R.string.action_settings), ignoreCase = true).performClick()
        rule.waitForText(s(R.string.settings_title))
        rule.onNodeWithText(s(R.string.about_title)).performScrollTo().performClick()
        rule.waitForText("Shakoor")
        rule.waitForText(s(R.string.update_title))
        val hits = rule.onAllNodes(hasText("github", substring = true, ignoreCase = true), useUnmergedTree = true).fetchSemanticsNodes()
        TestSupport.shot(rule, "103-om-appen-utan-github")
        assertTrue("GitHub ska inte synas i Om appen", hits.isEmpty())
    }
}
