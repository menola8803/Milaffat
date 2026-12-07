package app.milaffat.ui.tv

import android.Manifest
import android.app.Activity
import android.content.ComponentName
import android.content.Intent
import android.graphics.BitmapFactory
import android.media.projection.MediaProjectionManager
import android.os.Build
import android.provider.Settings
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.Check
import androidx.compose.material.icons.automirrored.outlined.ArrowBack
import androidx.compose.material.icons.outlined.ConnectedTv
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import app.milaffat.R
import app.milaffat.tv.DirectTv
import app.milaffat.tv.ScreenShare
import app.milaffat.tv.ScreenShareService
import app.milaffat.tv.ShareQuality
import app.milaffat.ui.components.CircleButton
import app.milaffat.ui.components.SectionLabel
import app.milaffat.ui.player.formatTime
import app.milaffat.ui.theme.Inter
import app.milaffat.ui.theme.LabelCaps
import app.milaffat.ui.theme.M
import app.milaffat.ui.theme.Serif
import app.milaffat.ui.wifi.QrCode
import kotlinx.coroutines.delay

private val Navy = Color(0xFF14233A)

@Composable
private fun Header(title: String, sub: String, onBack: () -> Unit) {
    val c = M.colors
    Row(Modifier.fillMaxWidth().padding(horizontal = 12.dp, vertical = 8.dp), verticalAlignment = Alignment.CenterVertically) {
        CircleButton(Icons.AutoMirrored.Outlined.ArrowBack, stringResource(R.string.action_back), onClick = onBack)
        Spacer(Modifier.width(14.dp))
        Column {
            Text(title, fontFamily = Serif, fontSize = 26.sp, color = c.text, maxLines = 1)
            Text(sub, fontFamily = Inter, fontSize = 14.sp, color = c.textMuted, maxLines = 1)
        }
    }
}

@Composable
private fun BottomButtons(left: String, onLeft: () -> Unit, right: String, onRight: () -> Unit, rightTag: String = "") {
    val c = M.colors
    Row(Modifier.fillMaxWidth().padding(16.dp), horizontalArrangement = Arrangement.spacedBy(12.dp)) {
        OutlinedButton(onClick = onLeft, modifier = Modifier.weight(1f).height(52.dp), shape = RoundedCornerShape(50)) {
            Text(left.uppercase(), style = LabelCaps, color = c.text)
        }
        Button(
            onClick = onRight, modifier = Modifier.weight(1f).height(52.dp).testTag(rightTag), shape = RoundedCornerShape(50),
            colors = ButtonDefaults.buttonColors(containerColor = Navy, contentColor = Color.White),
        ) { Text(right.uppercase(), style = LabelCaps, color = Color.White) }
    }
}

/** Dela skärm: telefonens skärm i TV:ns webbläsare. */
@Composable
fun ScreenShareScreen(onBack: () -> Unit) {
    val c = M.colors
    val ctx = LocalContext.current
    val st by ScreenShare.state.collectAsStateWithLifecycle()
    var now by remember { mutableLongStateOf(System.currentTimeMillis()) }
    var preview by remember { mutableStateOf<androidx.compose.ui.graphics.ImageBitmap?>(null) }
    LaunchedEffect(st.running) {
        while (st.running) {
            now = System.currentTimeMillis()
            ScreenShare.latestFrame()?.let { b ->
                preview = runCatching { BitmapFactory.decodeByteArray(b, 0, b.size)?.asImageBitmap() }.getOrNull()
            }
            delay(1000)
        }
    }
    LaunchedEffect(Unit) { ScreenShare.startServer() }
    val launcher = rememberLauncherForActivityResult(ActivityResultContracts.StartActivityForResult()) { r ->
        if (r.resultCode == Activity.RESULT_OK && r.data != null) {
            ScreenShare.startServer()
            ScreenShareService.start(ctx, r.resultCode, r.data!!)
        }
    }
    val start = {
        val mpm = ctx.getSystemService(MediaProjectionManager::class.java)
        launcher.launch(mpm.createScreenCaptureIntent())
    }

    Column(Modifier.fillMaxSize().background(c.background).systemBarsPadding()) {
        Header(stringResource(R.string.share_title), stringResource(R.string.share_sub), onBack)
        Column(Modifier.weight(1f).verticalScroll(rememberScrollState())) {
            // Live-ruta
            Column(Modifier.padding(horizontal = 16.dp).fillMaxWidth().clip(RoundedCornerShape(12.dp)).background(Navy).padding(16.dp)) {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Box(
                        Modifier.size(22.dp).clip(CircleShape)
                            .background(if (st.running && !st.paused) Color(0xFFE0554F) else Color(0xFF5B6575)),
                    )
                    Spacer(Modifier.width(10.dp))
                    Text(
                        stringResource(
                            when {
                                !st.running -> R.string.share_ready
                                st.paused -> R.string.share_paused
                                else -> R.string.share_live
                            },
                        ).uppercase(),
                        style = LabelCaps, color = Color.White, modifier = Modifier.weight(1f).testTag("share_status"),
                    )
                    if (st.running) Text(formatTime(now - st.startedAt), color = c.gold, fontFamily = Inter, fontSize = 15.sp)
                }
                Spacer(Modifier.height(12.dp))
                Box(
                    Modifier.fillMaxWidth().height(180.dp).clip(RoundedCornerShape(8.dp)).background(Color(0xFF0C1626))
                        .border(1.dp, Color(0xFF26364F), RoundedCornerShape(8.dp)),
                    contentAlignment = Alignment.Center,
                ) {
                    preview?.let { Image(it, null, contentScale = ContentScale.Fit, modifier = Modifier.fillMaxSize().padding(8.dp)) }
                        ?: Icon(Icons.Outlined.ConnectedTv, null, tint = Color(0xFF5B6575), modifier = Modifier.size(56.dp))
                }
                Spacer(Modifier.height(12.dp))
                Row {
                    Text(stringResource(R.string.share_browser), color = Color(0xFFB8C0CC), fontFamily = Inter, fontSize = 14.sp, modifier = Modifier.weight(1f), maxLines = 1, overflow = TextOverflow.Ellipsis)
                    Text(
                        st.quality.label + if (st.running) " · " + stringResource(R.string.share_viewers, st.viewers) else "",
                        color = Color(0xFFB8C0CC), fontFamily = Inter, fontSize = 14.sp,
                    )
                }
            }
            Spacer(Modifier.height(18.dp))
            SectionLabel(stringResource(R.string.share_show_on), Modifier.padding(horizontal = 20.dp))
            Row(Modifier.padding(horizontal = 20.dp, vertical = 12.dp), verticalAlignment = Alignment.CenterVertically) {
                Box(Modifier.size(26.dp).clip(CircleShape).background(c.gold), contentAlignment = Alignment.Center) {
                    Icon(Icons.Outlined.Check, null, tint = Color.White, modifier = Modifier.size(16.dp))
                }
                Spacer(Modifier.width(12.dp))
                Box(Modifier.size(48.dp).border(1.5.dp, c.gold, CircleShape), contentAlignment = Alignment.Center) {
                    Icon(Icons.Outlined.ConnectedTv, null, tint = c.gold, modifier = Modifier.size(24.dp))
                }
                Spacer(Modifier.width(14.dp))
                Column {
                    Text(stringResource(R.string.share_browser), fontFamily = Inter, fontSize = 17.sp, color = c.text)
                    Text(
                        st.url?.removePrefix("http://")?.let { stringResource(R.string.share_browser_sub, it) } ?: stringResource(R.string.share_no_wifi),
                        fontFamily = Inter, fontSize = 14.sp, color = c.textMuted, modifier = Modifier.testTag("share_url"),
                    )
                }
            }
            HorizontalDivider(color = c.line, modifier = Modifier.padding(horizontal = 20.dp))
            Spacer(Modifier.height(14.dp))
            SectionLabel(stringResource(R.string.share_quality), Modifier.padding(horizontal = 20.dp))
            Row(Modifier.padding(horizontal = 20.dp, vertical = 12.dp), horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                ShareQuality.entries.forEach { q ->
                    val sel = st.quality == q
                    Box(
                        Modifier.clip(RoundedCornerShape(4.dp))
                            .background(if (sel) c.surface else c.background)
                            .border(1.dp, c.line, RoundedCornerShape(4.dp))
                            .drawBehind { if (sel) drawRect(c.gold, size = size.copy(height = 3.dp.toPx())) }
                            .clickable(enabled = !st.running) { ScreenShare.setQuality(q) }
                            .padding(horizontal = 18.dp, vertical = 10.dp),
                    ) { Text(q.label.uppercase(), style = LabelCaps, color = c.text) }
                }
            }
            Text(
                stringResource(R.string.share_info), fontFamily = Inter, fontSize = 14.sp, color = c.textMuted,
                modifier = Modifier.padding(horizontal = 20.dp),
            )
            st.error?.let { Text(it, color = MaterialTheme.colorScheme.error, modifier = Modifier.padding(20.dp)) }
        }
        if (st.running) {
            BottomButtons(
                stringResource(if (st.paused) R.string.share_resume else R.string.share_pause), { ScreenShare.setPaused(!st.paused) },
                stringResource(R.string.share_stop), { ScreenShareService.stop(ctx) }, "share_main",
            )
        } else {
            BottomButtons(
                stringResource(R.string.action_back), onBack,
                stringResource(R.string.share_start), { start() }, "share_main",
            )
        }
    }
}

/** Direkt till TV: eget WiFi-nät från telefonen. */
@Composable
fun DirectTvScreen(onBack: () -> Unit, onPickFile: () -> Unit) {
    val c = M.colors
    val ctx = LocalContext.current
    val st by DirectTv.state.collectAsStateWithLifecycle()
    val perm = if (Build.VERSION.SDK_INT >= 33) Manifest.permission.NEARBY_WIFI_DEVICES else Manifest.permission.ACCESS_FINE_LOCATION
    val askPerm = rememberLauncherForActivityResult(ActivityResultContracts.RequestPermission()) { ok ->
        if (ok) DirectTv.start(ctx)
    }

    Column(Modifier.fillMaxSize().background(c.background).systemBarsPadding()) {
        Header(stringResource(R.string.direct_title), stringResource(R.string.direct_sub), onBack)
        Column(Modifier.weight(1f).verticalScroll(rememberScrollState()).padding(horizontal = 16.dp), verticalArrangement = Arrangement.spacedBy(12.dp)) {
            OptionCard(
                selected = true,
                title = stringResource(R.string.direct_local),
                sub = stringResource(R.string.direct_local_sub),
                tags = "DLNA · " + stringResource(R.string.share_browser),
            ) {}
            OptionCard(
                selected = false,
                title = stringResource(R.string.direct_hotspot),
                sub = stringResource(R.string.direct_hotspot_sub),
                tags = "Chromecast · DLNA · " + stringResource(R.string.share_browser),
            ) {
                val i = Intent(Intent.ACTION_MAIN).setComponent(ComponentName("com.android.settings", "com.android.settings.TetherSettings"))
                    .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
                runCatching { ctx.startActivity(i) }.onFailure {
                    runCatching { ctx.startActivity(Intent(Settings.ACTION_WIRELESS_SETTINGS).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)) }
                }
            }
            if (st.running && st.ssid != null) {
                Row(
                    Modifier.fillMaxWidth().clip(RoundedCornerShape(12.dp)).background(c.card).border(1.dp, c.line, RoundedCornerShape(12.dp)).padding(18.dp),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    QrCode(DirectTv.qrText(st.ssid!!, st.password), Modifier.size(120.dp), dark = c.text)
                    Spacer(Modifier.width(18.dp))
                    Column {
                        SectionLabel(stringResource(R.string.direct_network))
                        Text(st.ssid!!, fontFamily = Serif, fontSize = 22.sp, color = c.text, modifier = Modifier.testTag("direct_ssid"))
                        Spacer(Modifier.height(6.dp))
                        Text(stringResource(R.string.direct_password), fontFamily = Inter, fontSize = 15.sp, color = c.textMuted)
                        Text(st.password.orEmpty(), fontFamily = Inter, fontWeight = FontWeight.Bold, fontSize = 17.sp, color = c.text)
                        Text(stringResource(R.string.direct_scan), fontFamily = Inter, fontSize = 13.sp, color = c.textMuted)
                    }
                }
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Box(Modifier.size(24.dp).clip(CircleShape).background(c.gold), contentAlignment = Alignment.Center) {
                        Icon(Icons.Outlined.Check, null, tint = Color.White, modifier = Modifier.size(15.dp))
                    }
                    Spacer(Modifier.width(12.dp))
                    Text(stringResource(R.string.direct_running), fontFamily = Inter, fontSize = 16.sp, color = c.text)
                }
            }
            if (st.starting) CircularProgressIndicator(color = c.gold)
            st.error?.let { Text(it, color = MaterialTheme.colorScheme.error, modifier = Modifier.testTag("direct_error")) }
            Text(
                stringResource(R.string.direct_info), fontFamily = Inter, fontSize = 14.sp, color = c.textMuted,
                modifier = Modifier.fillMaxWidth().clip(RoundedCornerShape(12.dp)).border(1.dp, c.line, RoundedCornerShape(12.dp)).padding(16.dp),
            )
        }
        if (st.running) {
            BottomButtons(stringResource(R.string.direct_stop), { DirectTv.stop() }, stringResource(R.string.direct_send), onPickFile)
        } else {
            BottomButtons(
                stringResource(R.string.action_back), onBack,
                stringResource(R.string.direct_start), {
                    if (androidx.core.content.ContextCompat.checkSelfPermission(ctx, perm) == android.content.pm.PackageManager.PERMISSION_GRANTED) DirectTv.start(ctx)
                    else askPerm.launch(perm)
                }, "direct_main",
            )
        }
    }
}

@Composable
private fun OptionCard(selected: Boolean, title: String, sub: String, tags: String, onClick: () -> Unit) {
    val c = M.colors
    val shape = RoundedCornerShape(10.dp)
    Row(
        Modifier.fillMaxWidth().clip(shape).background(if (selected) c.surface else c.card).border(1.dp, c.line, shape)
            .drawBehind { if (selected) drawRect(c.gold, size = size.copy(height = 3.dp.toPx())) }
            .clickable(onClick = onClick).padding(18.dp),
    ) {
        Box(
            Modifier.size(28.dp).clip(CircleShape).background(if (selected) c.gold else Color.Transparent)
                .border(1.dp, if (selected) c.gold else c.line, CircleShape),
            contentAlignment = Alignment.Center,
        ) { if (selected) Icon(Icons.Outlined.Check, null, tint = Color.White, modifier = Modifier.size(16.dp)) }
        Spacer(Modifier.width(14.dp))
        Column {
            Text(title, fontFamily = Inter, fontWeight = FontWeight.SemiBold, fontSize = 18.sp, color = c.text)
            Text(sub, fontFamily = Inter, fontSize = 15.sp, color = c.textMuted)
            Spacer(Modifier.height(4.dp))
            Text(tags.uppercase(), style = LabelCaps, color = c.gold)
        }
    }
}
