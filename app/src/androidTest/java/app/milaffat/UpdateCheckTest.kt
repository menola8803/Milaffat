package app.milaffat

import androidx.test.ext.junit.runners.AndroidJUnit4
import app.milaffat.update.Updater
import kotlinx.coroutines.runBlocking
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith

/**
 * Uppdateringskollen mot riktiga GitHub, med samma anrop som telefonen gör.
 * Testar också att den fungerar när GitHubs API inte svarar (som när gränsen på
 * 60 frågor i timmen är nådd på ett mobilnät).
 */
@RunWith(AndroidJUnit4::class)
class UpdateCheckTest {
    private val realApi = Updater.apiUrl

    @After fun restore() { Updater.apiUrl = realApi }

    private fun check(r: app.milaffat.update.Release) {
        assertTrue(r.version, r.version.matches(Regex("""\d+\.\d+\.\d+""")))
        assertTrue(r.apkUrl, r.apkUrl.endsWith(".apk"))
    }

    @Test fun apiWorks() = runBlocking { check(Updater.latest()) }

    @Test fun worksWhenApiIsBlocked() = runBlocking {
        val viaApi = Updater.latest()
        // Låtsas att API:et svarar med fel
        Updater.apiUrl = "https://api.github.com/repos/${Updater.REPO}/releases/finns-inte"
        val viaWeb = Updater.latest()
        check(viaWeb)
        assertEquals(viaApi.version, viaWeb.version)
    }

    @Test fun bothWebRoutesAgree() {
        val a = Updater.latestFromWeb("https://github.com/${Updater.REPO}/releases/latest")
        val b = Updater.latestFromWeb("https://github.com/${Updater.REPO}/releases/latest/download/Milaffat.apk")
        check(a); check(b)
        assertEquals(a.version, b.version)
    }
}
