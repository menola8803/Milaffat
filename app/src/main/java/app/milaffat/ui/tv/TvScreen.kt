package app.milaffat.ui.tv

import android.content.Intent
import android.provider.Settings
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.Close
import androidx.compose.material.icons.outlined.ConnectedTv
import androidx.compose.material.icons.outlined.Pause
import androidx.compose.material.icons.outlined.PlayArrow
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import app.milaffat.R
import app.milaffat.tv.TvCenter
import app.milaffat.tv.TvTarget
import app.milaffat.ui.components.CircleButton
import app.milaffat.ui.components.ScreenTopBar
import app.milaffat.ui.components.SectionLabel
import app.milaffat.ui.components.SettingDivider
import app.milaffat.ui.player.formatTime
import app.milaffat.ui.theme.Inter
import app.milaffat.ui.theme.LabelCaps
import app.milaffat.ui.theme.M
import app.milaffat.ui.theme.Serif
import java.io.File

/** Visa på TV. [pendingPath] är filen som ska skickas när man väljer en TV. */
@Composable
fun TvScreen(pendingPath: String?, onShareScreen: () -> Unit = {}, onDirect: () -> Unit = {}, onBack: () -> Unit) {
    val c = M.colors
    val ctx = LocalContext.current
    val st by TvCenter.state.collectAsStateWithLifecycle()
    var pending by remember { mutableStateOf(pendingPath) }

    DisposableEffect(Unit) {
        TvCenter.startSearch(ctx)
        onDispose { TvCenter.stopSearch() }
    }

    Column(
        Modifier.fillMaxSize().background(c.background).systemBarsPadding().verticalScroll(rememberScrollState()),
    ) {
        ScreenTopBar(stringResource(R.string.tv_title), onBack)

        // Det som spelas just nu
        if (st.active != null) {
            Card(Modifier.testTag("tv_now")) {
                Box(
                    Modifier.fillMaxWidth().height(150.dp)
                        .background(Brush.verticalGradient(listOf(c.surface, c.background))),
                    contentAlignment = Alignment.Center,
                ) {
                    if (st.sending) {
                        CircularProgressIndicator(color = c.gold)
                    } else if (!st.isImage) {
                        Box(
                            Modifier.size(84.dp).clip(CircleShape).background(c.card).border(1.5.dp, c.gold, CircleShape)
                                .clickable { TvCenter.togglePause() },
                            contentAlignment = Alignment.Center,
                        ) {
                            Icon(
                                if (st.playing) Icons.Outlined.Pause else Icons.Outlined.PlayArrow,
                                stringResource(if (st.playing) R.string.player_pause else R.string.player_play),
                                tint = c.gold, modifier = Modifier.size(40.dp),
                            )
                        }
                    } else {
                        Icon(Icons.Outlined.ConnectedTv, null, tint = c.gold, modifier = Modifier.size(56.dp))
                    }
                    Box(Modifier.align(Alignment.TopEnd).padding(10.dp)) {
                        CircleButton(Icons.Outlined.Close, stringResource(R.string.tv_stop), size = 38.dp) { TvCenter.stop() }
                    }
                }
                Column(Modifier.padding(20.dp)) {
                    Text(
                        stringResource(if (st.isImage) R.string.tv_showing_on else R.string.tv_playing_on, st.active!!.name).uppercase(),
                        style = LabelCaps, color = c.gold, maxLines = 1, overflow = TextOverflow.Ellipsis,
                    )
                    Spacer(Modifier.height(8.dp))
                    Text(st.title.orEmpty(), fontFamily = Serif, fontSize = 24.sp, color = c.text, maxLines = 2, overflow = TextOverflow.Ellipsis)
                    if (!st.isImage && st.duration > 0) {
                        Spacer(Modifier.height(10.dp))
                        Slider(
                            value = st.position.toFloat().coerceIn(0f, st.duration.toFloat()),
                            onValueChange = {},
                            onValueChangeFinished = null,
                            valueRange = 0f..st.duration.toFloat(),
                            colors = SliderDefaults.colors(thumbColor = c.gold, activeTrackColor = c.gold, inactiveTrackColor = c.line),
                            modifier = Modifier.fillMaxWidth(),
                        )
                        Row {
                            Text(formatTime(st.position * 1000), fontFamily = Inter, fontSize = 13.sp, color = c.textMuted)
                            Spacer(Modifier.weight(1f))
                            Text(formatTime(st.duration * 1000), fontFamily = Inter, fontSize = 13.sp, color = c.textMuted)
                        }
                    }
                }
            }
            Spacer(Modifier.height(14.dp))
        } else if (pending == null) {
            Text(
                stringResource(R.string.tv_pick_file), fontFamily = Inter, fontSize = 15.sp, color = c.textMuted,
                modifier = Modifier.padding(horizontal = 20.dp, vertical = 8.dp),
            )
        } else {
            Text(
                File(pending!!).name, fontFamily = Serif, fontSize = 22.sp, color = c.text,
                modifier = Modifier.padding(horizontal = 20.dp, vertical = 8.dp),
            )
        }

        st.error?.let {
            Text(
                stringResource(R.string.tv_error, it), color = MaterialTheme.colorScheme.error, fontSize = 14.sp,
                modifier = Modifier.padding(horizontal = 20.dp, vertical = 6.dp).clickable { TvCenter.clearError() },
            )
        }

        Card {
            Row(Modifier.padding(start = 20.dp, top = 18.dp, end = 20.dp), verticalAlignment = Alignment.CenterVertically) {
                SectionLabel(stringResource(R.string.tv_devices), Modifier.weight(1f))
                if (st.searching) CircularProgressIndicator(Modifier.size(16.dp), color = c.gold, strokeWidth = 2.dp)
            }
            if (st.devices.isEmpty()) {
                Text(
                    stringResource(if (st.searching) R.string.tv_searching else R.string.tv_none),
                    fontFamily = Inter, fontSize = 15.sp, color = c.textMuted, modifier = Modifier.padding(20.dp),
                )
            }
            st.devices.forEachIndexed { i, d ->
                if (i > 0) SettingDivider()
                DeviceRow(d, connected = st.active?.id == d.id) {
                    val f = pending?.let(::File) ?: return@DeviceRow
                    TvCenter.send(ctx, d, f)
                }
            }
            Spacer(Modifier.height(6.dp))
        }
        Text(
            stringResource(R.string.tv_via_wifi), fontFamily = Inter, fontSize = 14.sp, color = c.textMuted,
            modifier = Modifier.fillMaxWidth().padding(14.dp), textAlign = androidx.compose.ui.text.style.TextAlign.Center,
        )

        Card {
            SectionLabel(stringResource(R.string.tv_screen), Modifier.padding(start = 20.dp, top = 18.dp))
            Row(Modifier.padding(20.dp), horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                Button(
                    onClick = onShareScreen,
                    shape = RoundedCornerShape(50),
                    colors = ButtonDefaults.buttonColors(containerColor = androidx.compose.ui.graphics.Color(0xFF14233A)),
                    modifier = Modifier.testTag("tv_share_screen"),
                ) { Text(stringResource(R.string.share_title).uppercase(), style = LabelCaps, color = androidx.compose.ui.graphics.Color.White) }
                OutlinedButton(
                    onClick = {
                        val i = Intent(Settings.ACTION_CAST_SETTINGS).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
                        runCatching { ctx.startActivity(i) }.onFailure {
                            runCatching { ctx.startActivity(Intent(Settings.ACTION_WIRELESS_SETTINGS).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)) }
                        }
                    },
                    shape = RoundedCornerShape(50),
                ) { Text(stringResource(R.string.tv_smart_view).uppercase(), style = LabelCaps, color = c.text) }
            }
            Text(
                stringResource(R.string.tv_smart_view_sub), fontFamily = Inter, fontSize = 14.sp, color = c.textMuted,
                modifier = Modifier.padding(start = 20.dp, end = 20.dp),
            )
            Text(
                stringResource(R.string.direct_title) + " →", fontFamily = Inter, fontSize = 15.sp, color = c.gold,
                modifier = Modifier.padding(start = 20.dp, end = 20.dp, top = 8.dp, bottom = 18.dp).clickable(onClick = onDirect).testTag("tv_direct"),
            )
        }
        Spacer(Modifier.height(24.dp))
    }
}

@Composable
private fun Card(modifier: Modifier = Modifier, content: @Composable ColumnScope.() -> Unit) {
    val c = M.colors
    Column(
        modifier
            .padding(horizontal = 16.dp)
            .fillMaxWidth()
            .clip(RoundedCornerShape(12.dp))
            .background(c.card)
            .border(1.dp, c.line, RoundedCornerShape(12.dp)),
        content = content,
    )
}

@Composable
private fun DeviceRow(d: TvTarget, connected: Boolean, onChoose: () -> Unit) {
    val c = M.colors
    Row(
        Modifier.fillMaxWidth().padding(horizontal = 20.dp, vertical = 14.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Box(Modifier.size(48.dp).border(1.dp, c.line, CircleShape), contentAlignment = Alignment.Center) {
            Icon(Icons.Outlined.ConnectedTv, null, tint = c.text, modifier = Modifier.size(24.dp))
        }
        Spacer(Modifier.width(14.dp))
        Column(Modifier.weight(1f)) {
            Text(d.name, fontFamily = Inter, fontSize = 17.sp, color = c.text, maxLines = 1, overflow = TextOverflow.Ellipsis)
            Text(d.subtitle, fontFamily = Inter, fontSize = 13.sp, color = c.textMuted, maxLines = 1, overflow = TextOverflow.Ellipsis)
        }
        if (connected) {
            Text(stringResource(R.string.tv_connected).uppercase(), style = LabelCaps, color = c.gold)
        } else {
            OutlinedButton(onClick = onChoose, shape = RoundedCornerShape(4.dp), modifier = Modifier.testTag("tv_choose_${d.name}")) {
                Text(stringResource(R.string.tv_choose).uppercase(), style = LabelCaps, color = c.text)
            }
        }
    }
}
