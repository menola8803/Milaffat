package app.milaffat.ui.files

import app.milaffat.ui.components.MDialog
import app.milaffat.ui.components.DialogConfirm
import app.milaffat.ui.components.DialogDismiss
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.Lock
import androidx.compose.material.icons.outlined.Close
import androidx.compose.material.icons.outlined.Visibility
import androidx.compose.material.icons.outlined.VisibilityOff
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.ui.text.input.VisualTransformation
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties
import app.milaffat.R
import app.milaffat.fs.ArchiveFormat
import app.milaffat.fs.Archives
import app.milaffat.ui.components.CircleButton
import app.milaffat.ui.components.SectionLabel
import app.milaffat.ui.theme.Inter
import app.milaffat.ui.theme.LabelCaps
import app.milaffat.ui.theme.M
import app.milaffat.ui.theme.Serif

private val Navy = Color(0xFF14233A)

@Composable
internal fun PasswordField(value: String, onChange: (String) -> Unit, label: String, tag: String, show: Boolean, onToggle: (() -> Unit)?) {
    OutlinedTextField(
        value = value, onValueChange = onChange, label = { Text(label) }, singleLine = true,
        visualTransformation = if (show) VisualTransformation.None else PasswordVisualTransformation(),
        keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Password, autoCorrectEnabled = false),
        trailingIcon = onToggle?.let { t ->
            { IconButton(onClick = t) { Icon(if (show) Icons.Outlined.VisibilityOff else Icons.Outlined.Visibility, stringResource(R.string.arc_show_password)) } }
        },
        modifier = Modifier.fillMaxWidth().testTag(tag),
    )
}

/** Skapa arkiv: namn, format, komprimering och lösenord. */
@Composable
fun CreateArchiveDialog(
    /** Öppnad från Lås-knappen: ZIP med lösenord är förvalt. */
    locked: Boolean = false,
    defaultName: String,
    count: Int,
    bytes: String,
    onDismiss: () -> Unit,
    onCreate: (name: String, format: ArchiveFormat, level: Int, password: CharArray?, removeOriginals: Boolean) -> Unit,
) {
    val c = M.colors
    var name by remember { mutableStateOf(defaultName) }
    var format by remember { mutableStateOf(ArchiveFormat.ZIP) }
    var level by remember { mutableFloatStateOf(5f) }
    var protect by remember { mutableStateOf(locked) }
    var removeOriginals by remember { mutableStateOf(locked) }
    var pw by remember { mutableStateOf("") }
    var pw2 by remember { mutableStateOf("") }
    var show by remember { mutableStateOf(false) }
    val canProtect = format.supportsPassword
    val mismatch = protect && canProtect && pw2.isNotEmpty() && pw != pw2
    val ok = name.isNotBlank() && (!protect || !canProtect || (pw.isNotEmpty() && pw == pw2))

    Dialog(onDismissRequest = onDismiss, properties = DialogProperties(usePlatformDefaultWidth = false)) {
        Column(Modifier.fillMaxSize().background(c.background).systemBarsPadding()) {
            Row(Modifier.fillMaxWidth().padding(horizontal = 12.dp, vertical = 8.dp), verticalAlignment = Alignment.CenterVertically) {
                Column(Modifier.weight(1f).padding(start = 8.dp)) {
                    Text(stringResource(if (locked) R.string.lock_title else R.string.arc_title), fontFamily = Serif, fontSize = 26.sp, color = c.text)
                    Text(stringResource(R.string.arc_selected, count, bytes), fontFamily = Inter, fontSize = 14.sp, color = c.textMuted)
                }
                CircleButton(Icons.Outlined.Close, stringResource(R.string.action_cancel), onClick = onDismiss)
            }
            Column(Modifier.weight(1f).verticalScroll(rememberScrollState()).padding(horizontal = 20.dp)) {
                SectionLabel(stringResource(R.string.arc_name))
                OutlinedTextField(
                    value = name, onValueChange = { name = it.replace('/', '_') }, singleLine = true,
                    suffix = { Text("." + format.ext, color = c.textMuted) },
                    modifier = Modifier.fillMaxWidth().testTag("arc_name"),
                )
                Spacer(Modifier.height(16.dp))
                SectionLabel(stringResource(R.string.arc_format))
                Row(Modifier.padding(vertical = 10.dp), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    ArchiveFormat.entries.forEach { f ->
                        val sel = f == format
                        Box(
                            Modifier.clip(RoundedCornerShape(4.dp)).background(if (sel) c.surface else c.background)
                                .border(1.dp, c.line, RoundedCornerShape(4.dp))
                                .drawBehind { if (sel) drawRect(c.gold, size = size.copy(height = 3.dp.toPx())) }
                                .clickable { format = f }.padding(horizontal = 14.dp, vertical = 10.dp).testTag("arc_fmt_${f.name}"),
                        ) { Text(f.label, style = LabelCaps, color = c.text) }
                    }
                }
                Spacer(Modifier.height(8.dp))
                SectionLabel(stringResource(R.string.arc_level))
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Text(stringResource(R.string.arc_fast), fontFamily = Inter, color = c.textMuted)
                    Slider(
                        value = level, onValueChange = { level = it }, valueRange = 0f..9f, steps = 8,
                        colors = SliderDefaults.colors(thumbColor = Navy, activeTrackColor = c.gold, inactiveTrackColor = c.line),
                        modifier = Modifier.weight(1f).padding(horizontal = 10.dp),
                    )
                    Text(stringResource(R.string.arc_max), fontFamily = Inter, color = c.textMuted)
                }
                Spacer(Modifier.height(12.dp))
                Column(Modifier.fillMaxWidth().clip(RoundedCornerShape(10.dp)).background(c.card).border(1.dp, c.line, RoundedCornerShape(10.dp)).padding(16.dp)) {
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        Box(Modifier.size(48.dp).border(1.5.dp, c.gold, CircleShape), contentAlignment = Alignment.Center) {
                            Icon(Icons.Outlined.Lock, null, tint = c.gold)
                        }
                        Spacer(Modifier.width(14.dp))
                        Column(Modifier.weight(1f)) {
                            Text(stringResource(R.string.arc_protect), fontFamily = Inter, fontWeight = FontWeight.SemiBold, fontSize = 17.sp, color = c.text)
                            Text(if (canProtect) "AES-256" else stringResource(R.string.arc_protect_zip), fontFamily = Inter, fontSize = 13.sp, color = c.textMuted)
                        }
                        Switch(
                            checked = protect && canProtect, enabled = canProtect, onCheckedChange = { protect = it },
                            colors = SwitchDefaults.colors(checkedTrackColor = Navy, checkedThumbColor = c.gold),
                            modifier = Modifier.testTag("arc_protect"),
                        )
                    }
                    if (protect && canProtect) {
                        Spacer(Modifier.height(10.dp))
                        PasswordField(pw, { pw = it }, stringResource(R.string.arc_password), "arc_pw", show) { show = !show }
                        val st = Archives.strength(pw)
                        Row(Modifier.padding(top = 8.dp), horizontalArrangement = Arrangement.spacedBy(4.dp)) {
                            repeat(4) { i -> Box(Modifier.weight(1f).height(4.dp).background(if (i < st) c.gold else c.line)) }
                        }
                        if (pw.isNotEmpty()) {
                            Text(
                                stringResource(when { st <= 1 -> R.string.arc_weak; st <= 2 -> R.string.arc_ok; else -> R.string.arc_strong }),
                                fontFamily = Inter, fontSize = 13.sp, color = c.textMuted,
                            )
                        }
                        Spacer(Modifier.height(6.dp))
                        PasswordField(pw2, { pw2 = it }, stringResource(R.string.arc_password2), "arc_pw2", show, null)
                        if (mismatch) Text(stringResource(R.string.arc_mismatch), color = MaterialTheme.colorScheme.error, fontSize = 13.sp)
                    }
                }
                Spacer(Modifier.height(12.dp))
                Row(
                    Modifier.fillMaxWidth().clip(RoundedCornerShape(10.dp)).background(c.card).border(1.dp, c.line, RoundedCornerShape(10.dp))
                        .padding(horizontal = 16.dp, vertical = 10.dp),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    Column(Modifier.weight(1f)) {
                        Text(stringResource(R.string.lock_remove), fontFamily = Inter, fontWeight = FontWeight.SemiBold, fontSize = 16.sp, color = c.text)
                        Text(stringResource(R.string.lock_remove_sub), fontFamily = Inter, fontSize = 13.sp, color = c.textMuted)
                    }
                    Switch(
                        checked = removeOriginals, onCheckedChange = { removeOriginals = it },
                        colors = SwitchDefaults.colors(checkedTrackColor = Navy, checkedThumbColor = c.gold),
                        modifier = Modifier.testTag("arc_remove"),
                    )
                }
                Spacer(Modifier.height(12.dp))
                Text(
                    stringResource(if (locked) R.string.lock_info else R.string.arc_info), fontFamily = Inter, fontSize = 14.sp, color = c.textMuted,
                    modifier = Modifier.fillMaxWidth().clip(RoundedCornerShape(10.dp)).border(1.dp, c.line, RoundedCornerShape(10.dp)).padding(14.dp),
                )
            }
            Row(Modifier.fillMaxWidth().padding(16.dp), horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                OutlinedButton(onClick = onDismiss, modifier = Modifier.weight(1f).height(52.dp), shape = RoundedCornerShape(50)) {
                    Text(stringResource(R.string.action_cancel).uppercase(), style = LabelCaps, color = c.text)
                }
                Button(
                    onClick = { onCreate(name, format, level.toInt(), if (protect && canProtect) pw.toCharArray() else null, removeOriginals) },
                    enabled = ok, modifier = Modifier.weight(1f).height(52.dp).testTag("arc_create"), shape = RoundedCornerShape(50),
                    colors = ButtonDefaults.buttonColors(containerColor = Navy),
                ) { Text(stringResource(if (locked) R.string.action_lock else R.string.arc_create).uppercase(), style = LabelCaps, color = Color.White) }
            }
        }
    }
}

/** Frågar efter lösenord till ett skyddat arkiv. */
@Composable
fun ArchivePasswordDialog(name: String, wrong: Boolean, onDismiss: () -> Unit, confirmLabel: Int = R.string.arc_unpack, onOk: (CharArray) -> Unit) {
    var pw by remember { mutableStateOf("") }
    var show by remember { mutableStateOf(false) }
    MDialog(
        onDismissRequest = onDismiss,
        containerColor = M.colors.card,
        title = { Text(name, fontFamily = Serif, color = M.colors.text) },
        text = {
            Column {
                Text(
                    stringResource(if (wrong) R.string.arc_wrong_password else R.string.arc_need_password),
                    color = if (wrong) MaterialTheme.colorScheme.error else M.colors.textMuted,
                )
                Spacer(Modifier.height(10.dp))
                PasswordField(pw, { pw = it }, stringResource(R.string.arc_password), "arc_unlock_pw", show) { show = !show }
            }
        },
        confirmButton = {
            DialogConfirm(onClick = { onOk(pw.toCharArray()) }, enabled = pw.isNotEmpty(), modifier = Modifier.testTag("arc_unlock")) {
                Text(stringResource(confirmLabel).uppercase())
            }
        },
        dismissButton = { DialogDismiss(onClick = onDismiss) { Text(stringResource(R.string.action_cancel).uppercase()) } },
    )
}
