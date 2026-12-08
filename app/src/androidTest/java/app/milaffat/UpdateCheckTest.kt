package app.milaffat

import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import app.milaffat.update.UpdateNet
import app.milaffat.update.Updater
import okhttp3.Dns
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

    @After fun restore() {
        Updater.apiUrl = realApi
        UpdateNet.systemDns = Dns.SYSTEM
        UpdateNet.dohEnabled = true
    }

    /** Som en VPN vars DNS inte svarar: telefonens namnuppslag misslyckas alltid. */
    private fun breakSystemDns() {
        UpdateNet.systemDns = object : Dns {
            override fun lookup(hostname: String): List<java.net.InetAddress> =
                throw java.net.UnknownHostException("Unable to resolve host \"$hostname\"")
        }
        // Inga sparade anslutningar, så att varje anrop måste slå upp namnet på nytt
        UpdateNet.client.connectionPool.evictAll()
        UpdateNet.lastLookup = ""
    }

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

    @Test fun worksWhenSystemDnsFails() = runBlocking {
        val normal = Updater.latest()
        breakSystemDns()
        val viaDoh = Updater.latest()
        check(viaDoh)
        assertEquals(normal.version, viaDoh.version)
        assertTrue(UpdateNet.lastLookup, UpdateNet.lastLookup.startsWith("doh"))
    }

    @Test fun downloadWorksWhenSystemDnsFails() = runBlocking {
        breakSystemDns()
        val r = Updater.latest()
        val ctx = InstrumentationRegistry.getInstrumentation().targetContext
        var progress = 0
        val apk = Updater.download(ctx, r) { progress = it }
        assertTrue("för liten: ${apk.length()}", apk.length() > 1_000_000)
        assertEquals(100, progress)
        assertTrue(UpdateNet.lastLookup, UpdateNet.lastLookup.startsWith("doh"))
        // En APK är en zip-fil som börjar med "PK"
        val head = apk.inputStream().use { ByteArray(2).also { b -> it.read(b) } }
        assertEquals("PK", String(head))
        apk.delete()
        Unit
    }
}
