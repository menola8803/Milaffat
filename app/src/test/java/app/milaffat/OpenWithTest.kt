package app.milaffat

import app.milaffat.fs.AppTarget
import app.milaffat.fs.OpenDecision
import app.milaffat.fs.OpenWithChoice
import app.milaffat.fs.OpenWithLogic
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/** Öppna filer med: val per filtyp sparas som text, och vad som händer när en fil öppnas. */
class OpenWithTest {
    private val viewer = AppTarget("com.example.viewer", "com.example.viewer.ViewActivity", "Visare | Pro")

    @Test fun encodeAndDecode() {
        assertNull(OpenWithLogic.encode(OpenWithChoice.Default))
        listOf(OpenWithChoice.Milaffat, OpenWithChoice.Ask, OpenWithChoice.App(viewer)).forEach { c ->
            assertEquals(c, OpenWithLogic.decode(OpenWithLogic.encode(c)))
        }
        assertEquals(OpenWithChoice.Default, OpenWithLogic.decode(null))
        assertEquals(OpenWithChoice.Default, OpenWithLogic.decode("app:trasig"))
        assertEquals(OpenWithChoice.Default, OpenWithLogic.decode("okänt"))
    }

    @Test fun decide() {
        val yes: (AppTarget) -> Boolean = { true }
        val no: (AppTarget) -> Boolean = { false }
        assertEquals(OpenDecision.DEFAULT, OpenWithLogic.decide(OpenWithChoice.Default, true, yes))
        assertEquals(OpenDecision.MILAFFAT, OpenWithLogic.decide(OpenWithChoice.Milaffat, true, yes))
        assertEquals("Milaffat kan inte: som vanligt", OpenDecision.DEFAULT, OpenWithLogic.decide(OpenWithChoice.Milaffat, false, yes))
        assertEquals(OpenDecision.ASK, OpenWithLogic.decide(OpenWithChoice.Ask, true, yes))
        assertEquals(OpenDecision.APP, OpenWithLogic.decide(OpenWithChoice.App(viewer), true, yes))
        assertEquals("avinstallerad app: fråga", OpenDecision.ASK, OpenWithLogic.decide(OpenWithChoice.App(viewer), true, no))
    }

    @Test fun groupsIncludeChosenTypes() {
        val all = OpenWithLogic.groups.flatMap { it.second }
        assertTrue(listOf("jpg", "mp4", "mp3", "txt", "pdf", "zip", "cer").all { it in all })
        assertEquals("inga dubbletter", all.size, all.toSet().size)
        val withExtra = OpenWithLogic.groupsWith(setOf("jpg", "qqq")).flatMap { it.second }
        assertEquals(1, withExtra.count { it == "qqq" })
        assertEquals(1, withExtra.count { it == "jpg" })
    }
}
