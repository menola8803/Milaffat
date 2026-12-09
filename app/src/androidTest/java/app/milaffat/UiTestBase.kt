package app.milaffat

import android.content.Context
import android.os.Environment
import androidx.compose.ui.test.*
import androidx.compose.ui.test.junit4.createEmptyComposeRule
import androidx.test.core.app.ActivityScenario
import androidx.test.core.app.ApplicationProvider
import app.milaffat.TestSupport.waitForText
import app.milaffat.data.AppSettings
import app.milaffat.data.Settings
import org.junit.After
import org.junit.Rule
import java.io.File

/** Gemensamt för testerna av version 2: en egen testmapp, appen startad, hjälp för att öppna filer. */
abstract class UiTestBase(private val folderName: String) {
    @get:Rule val rule = createEmptyComposeRule()
    protected val ctx: Context get() = ApplicationProvider.getApplicationContext()
    protected fun s(id: Int, vararg a: Any) = ctx.getString(id, *a)
    protected val dir: File get() = File(Environment.getExternalStorageDirectory(), folderName)
    protected var scenario: ActivityScenario<MainActivity>? = null

    /** Skapa filerna i [dir] och starta appen. */
    protected fun start(settings: AppSettings = AppSettings(rememberLocation = false, backTwice = false), files: (File) -> Unit) {
        TestSupport.grantPermissions()
        dir.deleteRecursively()
        dir.mkdirs()
        files(dir)
        Settings.update { settings }
        scenario = ActivityScenario.launch(MainActivity::class.java)
        rule.waitForText(s(R.string.active_panel), timeout = 15_000)
        rule.waitForText(s(R.string.internal_storage), timeout = 15_000)
    }

    @After fun closeAll() {
        runCatching { scenario?.close() }
        dir.deleteRecursively()
        Settings.update { AppSettings(rememberLocation = false, backTwice = false) }
    }

    protected fun inTree(name: String) = hasText(name) and hasAnyAncestor(hasTestTag("tree0"))

    protected fun openFolder() {
        rule.onNodeWithTag("tree0").performScrollToNode(hasText(folderName))
        rule.onNode(inTree(folderName)).performClick()
        rule.waitForIdle()
    }

    protected fun tapFile(name: String) {
        rule.waitForText(name)
        rule.onNodeWithTag("tree0").performScrollToNode(hasText(name))
        rule.onNode(inTree(name)).performClick()
        rule.waitForIdle()
    }

    protected fun waitTag(tag: String, unmerged: Boolean = false, timeout: Long = 10_000) {
        try {
            rule.waitUntil(timeout) { rule.onAllNodes(hasTestTag(tag), useUnmergedTree = unmerged).fetchSemanticsNodes().isNotEmpty() }
        } catch (e: Throwable) {
            // Visa vad som syns när en väntan misslyckas, så att felet går att förstå
            runCatching { TestSupport.shot(rule, "FEL-${tag.take(30)}") }
            runCatching { rule.onAllNodes(isRoot()).fetchSemanticsNodes().forEachIndexed { i, _ -> rule.onAllNodes(isRoot())[i].printToLog("FEL-$tag") } }
            throw e
        }
    }

    protected fun back() {
        scenario?.onActivity { it.onBackPressedDispatcher.onBackPressed() }
        rule.waitForIdle()
    }
}
