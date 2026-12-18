package app.milaffat

import android.content.Context
import androidx.compose.ui.test.*
import androidx.compose.ui.test.junit4.createEmptyComposeRule
import androidx.test.core.app.ActivityScenario
import androidx.test.core.app.ApplicationProvider
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import androidx.test.uiautomator.By
import androidx.test.uiautomator.UiDevice
import androidx.test.uiautomator.Until
import app.milaffat.TestSupport.waitForText
import app.milaffat.data.AppSettings
import app.milaffat.data.Settings
import app.milaffat.update.NetAccess
import app.milaffat.update.UpdateCenter
import app.milaffat.update.UpdateNet
import kotlinx.coroutines.runBlocking
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith

/**
 * Som när "Mobildata" är avstängt för Milaffat i telefonens Appinfo: telefonen har nät,
 * men appen får inte använda det. Se [setAppNetwork] för hur det görs i testet.
 */
@RunWith(AndroidJUnit4::class)
class NetAccessTest {
    @get:Rule val rule = createEmptyComposeRule()
    private val ctx: Context get() = ApplicationProvider.getApplicationContext()
    private fun s(id: Int) = ctx.getString(id)

    /**
     * Stänger nätet för appen. Emulatorn (Android 14) har inget kommando som stänger nätet för en
     * enda app, så här görs det inne i appen: alla anslutningar nekas med samma fel som Android ger
     * (EPERM) och namnuppslag misslyckas. Telefonen har fortfarande nät.
     */
    private fun setAppNetwork(on: Boolean) {
        if (on) {
            NetAccess.connect = { addr, t -> java.net.Socket().use { it.connect(addr, t) } }
            UpdateNet.systemDns = okhttp3.Dns.SYSTEM
            UpdateNet.dohEnabled = true
        } else {
            NetAccess.connect = { _, _ -> throw java.net.SocketException("connect failed: EPERM (Operation not permitted)") }
            UpdateNet.systemDns = object : okhttp3.Dns {
                override fun lookup(hostname: String): List<java.net.InetAddress> =
                    throw java.net.UnknownHostException("Unable to resolve host \"$hostname\": No address associated with hostname")
            }
            UpdateNet.dohEnabled = false
        }
        UpdateNet.client.connectionPool.evictAll()
    }

    @Before fun setup() {
        TestSupport.grantPermissions()
        Settings.update { AppSettings(rememberLocation = false, backTwice = false) }
    }

    @After fun teardown() { setAppNetwork(true) }

    @Test fun normalNetworkIsOk() = runBlocking {
        assertEquals(NetAccess.State.OK, NetAccess.check(ctx))
    }

    @Test fun blockedAppIsDetectedAndExplained() {
        setAppNetwork(false)
        assertEquals(NetAccess.State.BLOCKED, runBlocking { NetAccess.check(ctx) })

        // Uppdateringskollen säger att nätet är stängt för appen, inte bara "fel"
        runBlocking { UpdateCenter.check() }
        assertTrue(UpdateCenter.state.value.toString(), UpdateCenter.state.value.blocked)

        // Appen frågar när den startar
        val scenario = ActivityScenario.launch(MainActivity::class.java)
        rule.waitUntil(20_000) { rule.onAllNodes(hasTestTag("net_dialog")).fetchSemanticsNodes().isNotEmpty() }
        rule.waitForText(s(R.string.net_dialog_title))
        TestSupport.shot(rule, "90-fraga-om-internet")
        rule.onNodeWithTag("net_dialog_later").performClick()
        rule.waitGoneTag("net_dialog")

        // Om-sidan visar orsaken och en knapp
        rule.waitForText(s(R.string.active_panel), timeout = 15_000)
        rule.onNodeWithContentDescription(s(R.string.action_more)).performClick()
        rule.onNodeWithText(s(R.string.action_settings), ignoreCase = true).performClick()
        rule.waitForText(s(R.string.settings_title))
        rule.onNodeWithText(s(R.string.about_title)).performScrollTo().performClick()
        rule.waitForText(s(R.string.net_blocked))
        TestSupport.shot(rule, "91-om-appen-internet-avstangt")

        // Knappen öppnar Appinfo för Milaffat i telefonens inställningar
        val device = UiDevice.getInstance(InstrumentationRegistry.getInstrumentation())
        rule.onNodeWithTag("net_allow").performClick()
        assertTrue("Inställningar öppnades inte", device.wait(Until.hasObject(By.pkg("com.android.settings")), 10_000))
        device.pressBack()
        scenario.close()

        // Nätet på igen: allt fungerar
        setAppNetwork(true)
        assertEquals(NetAccess.State.OK, runBlocking { NetAccess.check(ctx) })
        runBlocking { UpdateCenter.check() }
        val st = UpdateCenter.state.value
        assertFalse(st.toString(), st.blocked || st.error)
    }

    private fun androidx.compose.ui.test.junit4.ComposeTestRule.waitGoneTag(tag: String) =
        waitUntil(10_000) { onAllNodes(hasTestTag(tag)).fetchSemanticsNodes().isEmpty() }
}
