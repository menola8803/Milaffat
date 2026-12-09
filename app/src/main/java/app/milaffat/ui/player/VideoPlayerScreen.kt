package app.milaffat.ui.player

import android.app.Activity
import android.content.pm.ActivityInfo
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.outlined.ArrowBack
import androidx.compose.material.icons.outlined.Fullscreen
import androidx.compose.material.icons.outlined.FullscreenExit
import androidx.compose.material.icons.outlined.Videocam
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.horizontalScroll
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.viewinterop.AndroidView
import androidx.media3.exoplayer.ExoPlayer
import androidx.media3.ui.AspectRatioFrameLayout
import androidx.media3.ui.PlayerView
import app.milaffat.R
import app.milaffat.media.AudioPlayer
import app.milaffat.media.MediaFormats
import app.milaffat.ui.components.ScreenTopBar
import app.milaffat.ui.components.SectionLabel
import app.milaffat.ui.files.Format
import app.milaffat.ui.theme.Inter
import app.milaffat.ui.theme.LabelCaps
import app.milaffat.ui.theme.M
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.withContext
import java.io.File

private val speeds = listOf(0.5f, 0.75f, 1f, 1.25f, 1.5f, 2f)

/** Videospelare (17-spelare): bild, tidslinje, föregående/spela/nästa, hastighet och listan i mappen. */
@Composable
fun VideoPlayerScreen(path: String, onBack: () -> Unit) {
    val c = M.colors
    val ctx = LocalContext.current
    val activity = ctx as? Activity
    val player = remember { ExoPlayer.Builder(ctx).build().also { PlayerProbe.player = it } }
    var playlist by remember { mutableStateOf(listOf(path)) }
    var fullscreen by remember { mutableStateOf(false) }
    var chrome by remember { mutableStateOf(true) }
    var speed by remember { mutableFloatStateOf(1f) }
    var mode by remember { mutableStateOf(PlayMode.load(ctx)) }
    var modeMenu by remember { mutableStateOf(false) }
    var muted by remember { mutableStateOf(false) }
    // Har filen något ljudspår? (null = vet inte än)
    var hasAudio by remember { mutableStateOf<Boolean?>(null) }
    DisposableEffect(player) {
        val l = object : androidx.media3.common.Player.Listener {
            override fun onTracksChanged(tracks: androidx.media3.common.Tracks) {
                hasAudio = if (tracks.groups.isEmpty()) null else tracks.containsType(androidx.media3.common.C.TRACK_TYPE_AUDIO)
            }
        }
        player.addListener(l)
        onDispose { player.removeListener(l) }
    }

    LaunchedEffect(path) {
        AudioPlayer.pause()
        val list = withContext(Dispatchers.IO) { MediaFormats.siblings(path, MediaFormats.video) }
        playlist = list
        // Spelaren får bara användas på huvudtråden
        withContext(Dispatchers.Main.immediate) {
            player.setMediaItems(list.map { MediaFormats.mediaItem(it) }, list.indexOf(path).coerceAtLeast(0), 0L)
            mode.apply(player)
            player.prepare()
            player.play()
        }
    }
    DisposableEffect(Unit) {
        onDispose {
            player.release()
            activity?.requestedOrientation = ActivityInfo.SCREEN_ORIENTATION_UNSPECIFIED
        }
    }
    val state = rememberPlayerUiState(player)
    LaunchedEffect(chrome, state.isPlaying, fullscreen) {
        if (chrome && fullscreen) {
            delay(3500)
            if (state.isPlaying) chrome = false
        }
    }

    val videoBox: @Composable (Modifier) -> Unit = { mod ->
        Box(
            mod
                .background(Color(0xFF0E1826))
                .clickable(interactionSource = remember { MutableInteractionSource() }, indication = null) { chrome = !chrome },
        ) {
            AndroidView(
                factory = {
                    PlayerView(it).apply {
                        useController = false
                        resizeMode = AspectRatioFrameLayout.RESIZE_MODE_FIT
                        this.player = player
                    }
                },
                modifier = Modifier.fillMaxSize(),
            )
            AnimatedVisibility(chrome, enter = fadeIn(), exit = fadeOut(), modifier = Modifier.fillMaxSize()) {
                Box(Modifier.fillMaxSize().background(Color.Black.copy(alpha = 0.25f))) {
                    if (fullscreen) {
                        IconButton(onClick = onBack, modifier = Modifier.align(Alignment.TopStart).padding(8.dp)) {
                            Icon(Icons.AutoMirrored.Outlined.ArrowBack, stringResource(R.string.action_back), tint = Color.White)
                        }
                    }
                    IconButton(
                        onClick = {
                            fullscreen = !fullscreen
                            activity?.requestedOrientation = if (fullscreen) ActivityInfo.SCREEN_ORIENTATION_SENSOR_LANDSCAPE else ActivityInfo.SCREEN_ORIENTATION_UNSPECIFIED
                        },
                        modifier = Modifier.align(Alignment.TopEnd).padding(8.dp),
                    ) {
                        Icon(if (fullscreen) Icons.Outlined.FullscreenExit else Icons.Outlined.Fullscreen, stringResource(R.string.player_rotate), tint = Color.White)
                    }
                    if (fullscreen) {
                        Box(
                            Modifier.align(Alignment.Center).size(84.dp).border(1.5.dp, c.gold, androidx.compose.foundation.shape.CircleShape),
                            contentAlignment = Alignment.Center,
                        ) { TransportButtons(state, c.gold, big = true) }
                        Timeline(
                            state, Color.White,
                            Modifier.align(Alignment.BottomCenter).fillMaxWidth().padding(horizontal = 16.dp, vertical = 6.dp),
                        )
                    }
                }
            }
        }
    }

    if (fullscreen) {
        videoBox(Modifier.fillMaxSize())
        androidx.activity.compose.BackHandler {
            fullscreen = false
            activity?.requestedOrientation = ActivityInfo.SCREEN_ORIENTATION_UNSPECIFIED
        }
        return
    }

    Column(Modifier.fillMaxSize().background(c.background).systemBarsPadding()) {
        ScreenTopBar(stringResource(R.string.player_title), onBack)
        videoBox(
            Modifier
                .padding(horizontal = 14.dp)
                .fillMaxWidth()
                .aspectRatio(16f / 10f)
                .clip(RoundedCornerShape(10.dp)),
        )
        Text(
            state.title, fontFamily = Inter, fontWeight = FontWeight.SemiBold, fontSize = 16.sp, color = c.text,
            maxLines = 1, overflow = TextOverflow.Ellipsis, modifier = Modifier.padding(start = 16.dp, end = 16.dp, top = 10.dp),
        )
        state.error?.let { Text(stringResource(R.string.player_error, it), color = Color(0xFFC0392B), modifier = Modifier.padding(horizontal = 16.dp)) }
        // Tidslinje och knappar syns alltid under videon (döljs bara i helskärm)
        Timeline(state, c.text, Modifier.fillMaxWidth().padding(horizontal = 14.dp).testTag("player_timeline"))
        Box(Modifier.fillMaxWidth(), contentAlignment = Alignment.Center) { TransportButtons(state, c.gold, big = true) }
        Row(
            Modifier.padding(horizontal = 14.dp, vertical = 6.dp).horizontalScroll(rememberScrollState()),
            horizontalArrangement = Arrangement.spacedBy(8.dp),
        ) {
            Chip(stringResource(R.string.player_speed, if (speed % 1f == 0f) "%.1f".format(speed) else speed.toString())) {
                speed = speeds[(speeds.indexOf(speed) + 1) % speeds.size]
                player.setPlaybackSpeed(speed)
            }
            if (hasAudio == false) {
                Chip(stringResource(R.string.player_no_audio), tag = "player_sound", enabled = false) {}
            } else {
                Chip(stringResource(if (muted) R.string.player_sound_off else R.string.player_sound_on), tag = "player_sound") {
                    muted = !muted
                    player.volume = if (muted) 0f else 1f
                }
            }
            Box {
                Chip(stringResource(mode.label), tag = "player_mode", selected = true) { modeMenu = true }
                DropdownMenu(expanded = modeMenu, onDismissRequest = { modeMenu = false }) {
                    PlayMode.entries.forEach { m ->
                        DropdownMenuItem(
                            text = { Text(stringResource(m.label) + if (m == mode) "  ✓" else "") },
                            onClick = {
                                mode = m
                                PlayMode.save(ctx, m)
                                m.apply(player)
                                modeMenu = false
                            },
                            modifier = Modifier.testTag("mode_${m.name}"),
                        )
                    }
                }
            }
        }
        SectionLabel(stringResource(R.string.player_in_folder), Modifier.padding(horizontal = 16.dp, vertical = 6.dp))
        LazyColumn(Modifier.fillMaxSize()) {
            itemsIndexed(playlist, key = { _, p -> p }) { i, p ->
                val f = remember(p) { File(p) }
                val current = i == state.index
                Row(
                    Modifier
                        .fillMaxWidth()
                        .background(if (current) c.selection else c.background)
                        .clickable { player.seekTo(i, 0L); player.play() }
                        .padding(horizontal = 16.dp, vertical = 12.dp),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    Icon(Icons.Outlined.Videocam, null, tint = c.gold)
                    Spacer(Modifier.width(12.dp))
                    Column(Modifier.weight(1f)) {
                        app.milaffat.ui.components.MiddleText(f.name, androidx.compose.ui.text.TextStyle(fontFamily = Inter, fontSize = 15.sp), c.text)
                        Text(Format.size(ctx, f.length()), fontFamily = Inter, fontSize = 12.sp, color = c.textMuted)
                    }
                }
                HorizontalDivider(color = c.line)
            }
        }
    }
}

/** Låter testerna läsa spelarens inställningar (läge, ljud). */
object PlayerProbe {
    @Volatile var player: ExoPlayer? = null
}

@Composable
private fun Chip(text: String, tag: String = "", enabled: Boolean = true, selected: Boolean = false, onClick: () -> Unit) {
    val c = M.colors
    Box(
        Modifier
            .clip(RoundedCornerShape(4.dp))
            .border(1.dp, if (selected) c.gold else c.line, RoundedCornerShape(4.dp))
            .background(c.card)
            .clickable(enabled = enabled, onClick = onClick)
            .then(if (tag.isNotEmpty()) Modifier.testTag(tag) else Modifier)
            .padding(horizontal = 12.dp, vertical = 8.dp),
    ) { Text(text.uppercase(), style = LabelCaps, color = if (enabled) c.text else c.textMuted, maxLines = 1) }
}

