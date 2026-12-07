package app.milaffat.ui.player

import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.Close
import androidx.compose.material.icons.outlined.MusicNote
import androidx.compose.material.icons.outlined.Pause
import androidx.compose.material.icons.outlined.PlayArrow
import androidx.compose.material.icons.outlined.SkipNext
import androidx.compose.material.icons.outlined.SkipPrevious
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.media3.common.Player
import app.milaffat.R
import app.milaffat.media.AudioPlayer
import app.milaffat.ui.theme.Inter
import app.milaffat.ui.theme.M
import kotlinx.coroutines.delay

fun formatTime(ms: Long): String {
    if (ms < 0) return "0:00"
    val s = ms / 1000
    val h = s / 3600
    val m = (s % 3600) / 60
    val sec = s % 60
    return if (h > 0) "%d:%02d:%02d".format(h, m, sec) else "%d:%02d".format(m, sec)
}

/** Läser spelarens läge och uppdaterar position två gånger per sekund. */
class PlayerUiState(val player: Player) {
    var isPlaying by mutableStateOf(player.isPlaying)
    var title by mutableStateOf(player.mediaMetadata.displayTitle?.toString() ?: player.mediaMetadata.title?.toString() ?: "")
    var position by mutableLongStateOf(player.currentPosition)
    var duration by mutableLongStateOf(player.duration.coerceAtLeast(0))
    var hasMedia by mutableStateOf(player.mediaItemCount > 0)
    var index by mutableIntStateOf(player.currentMediaItemIndex)
    var error by mutableStateOf<String?>(null)

    fun refresh() {
        isPlaying = player.isPlaying
        title = player.mediaMetadata.displayTitle?.toString() ?: player.mediaMetadata.title?.toString() ?: ""
        position = player.currentPosition
        duration = player.duration.coerceAtLeast(0)
        hasMedia = player.mediaItemCount > 0
        index = player.currentMediaItemIndex
    }
}

@Composable
fun rememberPlayerUiState(player: Player): PlayerUiState {
    val state = remember(player) { PlayerUiState(player) }
    DisposableEffect(player) {
        val l = object : Player.Listener {
            override fun onEvents(p: Player, events: Player.Events) {
                state.refresh()
            }

            override fun onPlayerError(error: androidx.media3.common.PlaybackException) {
                state.error = error.errorCodeName
            }
        }
        player.addListener(l)
        state.refresh()
        onDispose { player.removeListener(l) }
    }
    LaunchedEffect(player) {
        while (true) {
            state.position = player.currentPosition
            delay(500)
        }
    }
    return state
}

/** Tidslinje att spola i, med tider på båda sidor. */
@Composable
fun Timeline(state: PlayerUiState, textColor: Color, modifier: Modifier = Modifier) {
    val c = M.colors
    var dragging by remember { mutableStateOf<Float?>(null) }
    val dur = state.duration.coerceAtLeast(1)
    Row(modifier, verticalAlignment = Alignment.CenterVertically) {
        Text(formatTime(dragging?.let { (it * dur).toLong() } ?: state.position), color = textColor, fontFamily = Inter, fontSize = 13.sp)
        Slider(
            value = dragging ?: (state.position.toFloat() / dur).coerceIn(0f, 1f),
            onValueChange = { dragging = it },
            onValueChangeFinished = {
                dragging?.let { state.player.seekTo((it * dur).toLong()) }
                dragging = null
            },
            colors = SliderDefaults.colors(thumbColor = c.gold, activeTrackColor = c.gold, inactiveTrackColor = textColor.copy(alpha = 0.25f)),
            modifier = Modifier.weight(1f).padding(horizontal = 10.dp),
        )
        Text(formatTime(state.duration), color = textColor, fontFamily = Inter, fontSize = 13.sp)
    }
}

@Composable
fun TransportButtons(state: PlayerUiState, tint: Color, big: Boolean = false) {
    val p = state.player
    val size = if (big) 56.dp else 40.dp
    Row(verticalAlignment = Alignment.CenterVertically) {
        IconButton(onClick = { p.seekToPreviousMediaItem() }, enabled = p.hasPreviousMediaItem() || state.position > 3000) {
            Icon(Icons.Outlined.SkipPrevious, stringResource(R.string.player_prev), tint = tint)
        }
        IconButton(onClick = { if (p.isPlaying) p.pause() else { if (p.playbackState == Player.STATE_ENDED) p.seekTo(0); p.play() } }, modifier = Modifier.size(size)) {
            Icon(
                if (state.isPlaying) Icons.Outlined.Pause else Icons.Outlined.PlayArrow,
                stringResource(if (state.isPlaying) R.string.player_pause else R.string.player_play),
                tint = tint,
                modifier = Modifier.size(if (big) 40.dp else 28.dp),
            )
        }
        IconButton(onClick = { p.seekToNextMediaItem() }, enabled = p.hasNextMediaItem()) {
            Icon(Icons.Outlined.SkipNext, stringResource(R.string.player_next), tint = tint)
        }
    }
}

/** Liten musikpanel längst ner (17-spelare): titel, tid, tidslinje, föregående/spela/nästa. */
@Composable
fun MiniPlayer(modifier: Modifier = Modifier) {
    val c = M.colors
    val controller by AudioPlayer.controller.collectAsStateWithLifecycle()
    val player = controller ?: return
    val state = rememberPlayerUiState(player)
    if (!state.hasMedia) return
    Column(
        modifier
            .fillMaxWidth()
            .padding(horizontal = 10.dp, vertical = 6.dp)
            .clip(RoundedCornerShape(12.dp))
            .background(c.card)
            .padding(start = 10.dp, end = 4.dp, top = 8.dp, bottom = 4.dp),
    ) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            Box(
                Modifier.size(46.dp).clip(RoundedCornerShape(8.dp)).background(Color(0xFF14233A)),
                contentAlignment = Alignment.Center,
            ) { Icon(Icons.Outlined.MusicNote, null, tint = c.gold) }
            Spacer(Modifier.width(12.dp))
            Column(Modifier.weight(1f)) {
                Text(state.title, fontFamily = Inter, fontWeight = FontWeight.SemiBold, fontSize = 15.sp, color = c.text, maxLines = 1, overflow = TextOverflow.Ellipsis)
                Text(
                    stringResource(R.string.player_music) + " · " + formatTime(state.position) + " / " + formatTime(state.duration),
                    fontFamily = Inter, fontSize = 12.sp, color = c.textMuted,
                )
                state.error?.let { Text(stringResource(R.string.player_error, it), fontSize = 12.sp, color = Color(0xFFC0392B)) }
            }
            TransportButtons(state, c.text)
            IconButton(onClick = { AudioPlayer.close() }) { Icon(Icons.Outlined.Close, stringResource(R.string.player_close), tint = c.textMuted) }
        }
        Timeline(state, c.textMuted, Modifier.padding(end = 8.dp))
    }
}
