package app.milaffat

import androidx.compose.ui.test.*
import androidx.media3.common.Player
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import app.milaffat.TestSupport.waitForText
import app.milaffat.ui.player.PlayMode
import app.milaffat.ui.player.PlayerProbe
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import java.io.File

/** Videospelaren: knappar som syns, ljud av/på, Inget ljud i filen och uppspelningsläge. */
@RunWith(AndroidJUnit4::class)
class PlayerUiTest : UiTestBase("MilaffatVideo") {

    private fun onMain(block: () -> Unit) = InstrumentationRegistry.getInstrumentation().runOnMainSync(block)
    private fun <T> player(get: (androidx.media3.exoplayer.ExoPlayer) -> T): T {
        var v: T? = null
        onMain { v = get(PlayerProbe.player!!) }
        @Suppress("UNCHECKED_CAST") return v as T
    }

    private fun files(d: File) {
        TestVideo.write(File(d, "a-med-ljud.mp4"), withAudio = true)
        TestVideo.write(File(d, "b-utan-ljud.mp4"), withAudio = false)
    }

    @Test fun controlsSoundAndPlayMode() {
        PlayMode.save(ctx, PlayMode.ONE)
        start { files(it) }
        openFolder()
        tapFile("a-med-ljud.mp4")
        waitTag("player_timeline", timeout = 15_000)
        waitTag("player_mode")
        // Spela en är förvalt: spelaren stannar efter filen
        rule.waitUntil(10_000) { player { it.playbackState != Player.STATE_IDLE } }
        assertTrue(player { it.pauseAtEndOfMediaItems })
        assertEquals(Player.REPEAT_MODE_OFF, player { it.repeatMode })

        // Ljudspåret hittas, ljud av och på
        rule.waitUntil(15_000) { player { it.currentTracks.containsType(androidx.media3.common.C.TRACK_TYPE_AUDIO) } }
        rule.waitForText(s(R.string.player_sound_on), timeout = 3_000)
        rule.onNodeWithTag("player_sound").performClick()
        rule.waitForText(s(R.string.player_sound_off), timeout = 3_000)
        assertEquals(0f, player { it.volume })
        rule.onNodeWithTag("player_sound").performClick()
        assertEquals(1f, player { it.volume })

        // Läget: Upprepa alla, sedan Blanda
        rule.onNodeWithTag("player_mode").performClick()
        waitTag("mode_REPEAT_ALL")
        TestSupport.shot(rule, "86-video-lagesmeny")
        rule.onNodeWithTag("mode_REPEAT_ALL").performClick()
        assertEquals(Player.REPEAT_MODE_ALL, player { it.repeatMode })
        assertTrue(!player { it.pauseAtEndOfMediaItems })
        assertEquals(PlayMode.REPEAT_ALL, PlayMode.load(ctx))
        rule.onNodeWithTag("player_mode").performClick()
        waitTag("mode_SHUFFLE")
        rule.onNodeWithTag("mode_SHUFFLE").performClick()
        assertTrue(player { it.shuffleModeEnabled })
        rule.onNodeWithTag("player_mode").performClick()
        waitTag("mode_REPEAT_ONE")
        rule.onNodeWithTag("mode_REPEAT_ONE").performClick()
        assertEquals(Player.REPEAT_MODE_ONE, player { it.repeatMode })
        rule.onNodeWithTag("player_mode").performClick()
        waitTag("mode_ALL")
        rule.onNodeWithTag("mode_ALL").performClick()
        assertEquals(Player.REPEAT_MODE_OFF, player { it.repeatMode })
        assertTrue(!player { it.pauseAtEndOfMediaItems })
        TestSupport.shot(rule, "87-videospelare")

        // Knapparna syns fortfarande efter flera sekunder (döljs bara i helskärm)
        Thread.sleep(4500)
        rule.onNodeWithTag("player_timeline").assertIsDisplayed()
        back()

        // Filen utan ljud: Inget ljud i filen, och läget är ihågkommet
        tapFile("b-utan-ljud.mp4")
        rule.waitForText(s(R.string.player_no_audio), timeout = 15_000)
        assertEquals(PlayMode.ALL, PlayMode.load(ctx))
        TestSupport.shot(rule, "88-video-utan-ljud")
        back()
        PlayMode.save(ctx, PlayMode.ONE)
    }
}
