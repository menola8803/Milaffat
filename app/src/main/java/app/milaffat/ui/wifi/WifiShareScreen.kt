package app.milaffat.ui.wifi

import app.milaffat.ui.components.MDialog
import app.milaffat.ui.components.DialogConfirm
import app.milaffat.ui.components.DialogDismiss
import android.Manifest
import android.os.Build
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.Lock
import androidx.compose.material.icons.outlined.Router
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import app.milaffat.R
import app.milaffat.data.Settings
import app.milaffat.ui.components.GoldRingIcon
import app.milaffat.ui.components.ScreenTopBar
import app.milaffat.ui.components.SectionLabel
import app.milaffat.ui.components.SettingDivider
import app.milaffat.ui.components.SwitchRow
import app.milaffat.ui.theme.Inter
import app.milaffat.ui.theme.M
import app.milaffat.ui.theme.Serif
import app.milaffat.wifi.WifiServer
import app.milaffat.wifi.WifiServerService
import com.google.zxing.BarcodeFormat
import com.google.zxing.EncodeHintType
import com.google.zxing.qrcode.QRCodeWriter

@Composable
fun WifiShareScreen(onBack: () -> Unit) {
    val c = M.colors
    val ctx = LocalContext.current
    val st by WifiServer.state.collectAsStateWithLifecycle()
    val settings by Settings.state.collectAsStateWithLifecycle()
    var portDialog by remember { mutableStateOf(false) }
    val notifPermission = rememberLauncherForActivityResult(ActivityResultContracts.RequestPermission()) {
        WifiServerService.start(ctx)
    }
    fun toggle(on: Boolean) {
        if (on) {
            if (Build.VERSION.SDK_INT >= 33) notifPermission.launch(Manifest.permission.POST_NOTIFICATIONS)
            else WifiServerService.start(ctx)
        } else {
            WifiServerService.stop(ctx)
        }
    }
    LaunchedEffect(Unit) { WifiServer.refreshAddress() }

    Column(Modifier.fillMaxSize().background(c.background).systemBarsPadding()) {
        ScreenTopBar(stringResource(R.string.wifi_title), onBack)
        Column(
            Modifier.fillMaxSize().verticalScroll(rememberScrollState()).padding(horizontal = 16.dp),
            verticalArrangement = Arrangement.spacedBy(14.dp),
        ) {
            Card {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Column(Modifier.weight(1f)) {
                        Text(
                            stringResource(if (st.running) R.string.wifi_on else R.string.wifi_off),
                            fontFamily = Serif, fontSize = 22.sp, color = c.text,
                        )
                        Row(verticalAlignment = Alignment.CenterVertically) {
                            if (st.running) {
                                Box(Modifier.size(8.dp).clip(CircleShape).background(Color(0xFF2EAD6B)))
                                Spacer(Modifier.width(6.dp))
                            }
                            Text(
                                if (st.running) stringResource(R.string.wifi_clients, st.clients) else stringResource(R.string.wifi_off_sub),
                                fontFamily = Inter, fontSize = 14.sp, color = c.textMuted,
                            )
                        }
                    }
                    Switch(
                        checked = st.running,
                        onCheckedChange = { toggle(it) },
                        colors = SwitchDefaults.colors(checkedTrackColor = c.gold, checkedThumbColor = Color.White, uncheckedTrackColor = c.surface),
                    )
                }
                st.error?.let {
                    Spacer(Modifier.height(8.dp))
                    Text(stringResource(R.string.wifi_failed, it), color = Color(0xFFC0392B), fontSize = 13.sp)
                }
            }

            if (st.running) {
                Card(horizontal = Alignment.CenterHorizontally) {
                    SectionLabel(stringResource(R.string.wifi_open_in_browser))
                    Spacer(Modifier.height(8.dp))
                    if (st.url == null || st.url!!.contains("0.0.0.0")) {
                        Text(stringResource(R.string.wifi_no_network), color = c.textMuted)
                    } else {
                        Text(st.url!!, fontFamily = Inter, fontWeight = FontWeight.SemiBold, fontSize = 26.sp, color = c.gold)
                        Spacer(Modifier.height(14.dp))
                        QrCode(st.url!!, Modifier.size(200.dp), dark = c.text)
                    }
                    Spacer(Modifier.height(12.dp))
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        Text(stringResource(R.string.wifi_scan) + " ", fontFamily = Inter, fontSize = 15.sp, color = c.textMuted)
                        Text(st.pin, fontFamily = Inter, fontWeight = FontWeight.Bold, fontSize = 18.sp, color = c.text)
                    }
                }
            }

            Card {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    GoldRingIcon(Icons.Outlined.Lock, 40.dp)
                    Spacer(Modifier.width(12.dp))
                    Box(Modifier.weight(1f)) {
                        SwitchRow(
                            stringResource(R.string.wifi_readonly),
                            stringResource(R.string.wifi_readonly_sub),
                            settings.wifiReadOnly,
                        ) { v -> Settings.update { it.copy(wifiReadOnly = v) } }
                    }
                }
                SettingDivider()
                Row(
                    Modifier.fillMaxWidth().clickable(enabled = !st.running) { portDialog = true }.padding(vertical = 12.dp),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    GoldRingIcon(Icons.Outlined.Router, 40.dp)
                    Spacer(Modifier.width(12.dp))
                    Column(Modifier.weight(1f)) {
                        Text(stringResource(R.string.wifi_port), fontFamily = Inter, fontWeight = FontWeight.Medium, fontSize = 16.sp, color = c.text)
                        Text(settings.wifiPort.toString(), fontFamily = Inter, fontSize = 13.sp, color = c.textMuted)
                    }
                    if (!st.running) Text(stringResource(R.string.wifi_port_change).uppercase(), style = app.milaffat.ui.theme.LabelCaps, color = c.gold)
                }
            }

            if (st.activity.isNotEmpty()) {
                Card {
                    SectionLabel(stringResource(R.string.wifi_activity))
                    Spacer(Modifier.height(6.dp))
                    st.activity.forEach {
                        Text(it, fontFamily = Inter, fontSize = 14.sp, color = c.text, modifier = Modifier.padding(vertical = 4.dp))
                    }
                }
            }
            Spacer(Modifier.height(24.dp))
        }
    }

    if (portDialog) {
        var text by remember { mutableStateOf(settings.wifiPort.toString()) }
        MDialog(
            onDismissRequest = { portDialog = false },
            containerColor = c.card,
            title = { Text(stringResource(R.string.wifi_port_change)) },
            text = {
                OutlinedTextField(
                    text, { text = it.filter(Char::isDigit).take(5) }, singleLine = true,
                    keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number),
                )
            },
            confirmButton = {
                DialogConfirm(onClick = {
                    val p = text.toIntOrNull()
                    if (p != null && p in 1024..65535) Settings.update { it.copy(wifiPort = p) }
                    portDialog = false
                }) { Text(stringResource(R.string.action_ok).uppercase()) }
            },
            dismissButton = { DialogDismiss(onClick = { portDialog = false }) { Text(stringResource(R.string.action_cancel).uppercase()) } },
        )
    }
}

@Composable
private fun Card(horizontal: Alignment.Horizontal = Alignment.Start, content: @Composable ColumnScope.() -> Unit) {
    val c = M.colors
    Column(
        Modifier
            .fillMaxWidth()
            .clip(RoundedCornerShape(12.dp))
            .background(c.card)
            .border(1.dp, c.line, RoundedCornerShape(12.dp))
            .padding(18.dp),
        horizontalAlignment = horizontal,
        content = content,
    )
}

@Composable
fun QrCode(text: String, modifier: Modifier, dark: Color) {
    val matrix = remember(text) {
        QRCodeWriter().encode(text, BarcodeFormat.QR_CODE, 0, 0, mapOf(EncodeHintType.MARGIN to 0))
    }
    Canvas(modifier.background(Color.White).padding(10.dp)) {
        val n = matrix.width
        val cell = size.minDimension / n
        for (y in 0 until n) for (x in 0 until n) {
            if (matrix.get(x, y)) drawRect(dark.takeIf { it.luminanceSafe() < 0.5f } ?: Color(0xFF14233A), Offset(x * cell, y * cell), Size(cell + 0.5f, cell + 0.5f))
        }
    }
}

private fun Color.luminanceSafe(): Float = 0.2126f * red + 0.7152f * green + 0.0722f * blue
