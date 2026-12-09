package app.milaffat

import app.milaffat.ui.components.MiddleEllipsis
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class MiddleEllipsisTest {
    /** Låtsas att varje tecken är lika brett: får plats om högst [n] tecken. */
    private fun fitsChars(n: Int): (String) -> Boolean = { it.length <= n }

    @Test fun shortNameIsUnchanged() {
        assertEquals("brev.docx", MiddleEllipsis.shorten("brev.docx", fitsChars(20)))
    }

    @Test fun keepsExtensionAndStart() {
        val s = MiddleEllipsis.shorten("HMA-OSS-ZYGISK-HideMyApplist-module-v1.zip", fitsChars(18))
        assertEquals(18, s.length)
        assertTrue(s, s.endsWith("-v1.zip"))
        assertTrue(s, s.startsWith("HMA-OSS"))
        assertTrue(s, s.contains("…"))
    }

    @Test fun everyCommonExtensionStaysVisible() {
        for (ext in listOf("pdf", "docx", "xlsx", "mp4", "jpeg", "zip", "apk", "p12", "torrent")) {
            val s = MiddleEllipsis.shorten("VID-20261118-WA0028-mycket-langt-namn.$ext", fitsChars(20))
            assertTrue(s, s.endsWith(".$ext"))
            assertTrue(s, s.length <= 20)
        }
    }

    @Test fun nameWithoutExtensionKeepsEnd() {
        val s = MiddleEllipsis.shorten("com.whatsapp.mycket.lang.mapp", fitsChars(14))
        assertTrue(s, s.endsWith("mapp"))
        assertTrue(s.length <= 14)
    }

    @Test fun verySmallSpaceStillShowsSomething() {
        val s = MiddleEllipsis.shorten("abcdefghijklmnop.pdf", fitsChars(4))
        assertTrue(s, s.length <= 4)
        assertTrue(s, s.startsWith("…") || s.contains("…"))
    }
}
