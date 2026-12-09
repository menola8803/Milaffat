package app.milaffat.ui.player

import android.content.Context
import androidx.media3.common.Player
import androidx.media3.exoplayer.ExoPlayer
import app.milaffat.R

/** Hur videorna i en mapp spelas. Spela en är förvalt. */
enum class PlayMode(val label: Int) {
    ONE(R.string.mode_one),
    ALL(R.string.mode_all),
    REPEAT_ONE(R.string.mode_repeat_one),
    REPEAT_ALL(R.string.mode_repeat_all),
    SHUFFLE(R.string.mode_shuffle);

    /** Ställer in spelaren för läget. */
    fun apply(player: ExoPlayer) {
        player.pauseAtEndOfMediaItems = this == ONE
        player.shuffleModeEnabled = this == SHUFFLE
        player.repeatMode = when (this) {
            REPEAT_ONE -> Player.REPEAT_MODE_ONE
            REPEAT_ALL, SHUFFLE -> Player.REPEAT_MODE_ALL
            else -> Player.REPEAT_MODE_OFF
        }
    }

    companion object {
        private fun prefs(ctx: Context) = ctx.getSharedPreferences("spelare", Context.MODE_PRIVATE)
        fun load(ctx: Context): PlayMode = runCatching { valueOf(prefs(ctx).getString("mode", ONE.name)!!) }.getOrDefault(ONE)
        fun save(ctx: Context, m: PlayMode) = prefs(ctx).edit().putString("mode", m.name).apply()
    }
}
