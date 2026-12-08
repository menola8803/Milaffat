package app.milaffat

import androidx.test.ext.junit.runners.AndroidJUnit4
import app.milaffat.update.Updater
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith

/** Uppdateringskollen mot riktiga GitHub, även reservvägen utan API (som inte har någon frågegräns). */
@RunWith(AndroidJUnit4::class)
class UpdateCheckTest {
    @Test fun webFallbackFindsLatest() {
        val r = Updater.latestFromWeb()
        assertTrue(r.version, r.version.matches(Regex("""\d+\.\d+\.\d+""")))
        assertTrue(r.apkUrl, r.apkUrl.endsWith("/v${r.version}/Milaffat.apk"))
    }

    @Test fun latestWorks() = runBlocking {
        val r = Updater.latest()
        assertTrue(r.apkUrl.endsWith(".apk"))
    }
}
