package app.milaffat.ui.settings

import app.milaffat.ui.components.MDialog
import app.milaffat.ui.components.DialogDismiss
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.core.graphics.drawable.toBitmap
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import app.milaffat.R
import app.milaffat.ui.components.onMain
import app.milaffat.fs.AppTarget
import app.milaffat.fs.OpenWith
import app.milaffat.fs.OpenWithChoice
import app.milaffat.fs.OpenWithLogic
import app.milaffat.ui.components.ScreenTopBar
import app.milaffat.ui.components.SectionLabel
import app.milaffat.ui.components.SettingDivider
import app.milaffat.ui.theme.Inter
import app.milaffat.ui.theme.LabelCaps
import app.milaffat.ui.theme.M
import app.milaffat.ui.theme.Serif
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import java.io.File

/** Text för ett val: "Milaffat", "Fråga varje gång", appens namn eller "Standard". */
@Composable
fun choiceLabel(c: OpenWithChoice): String = when (c) {
    OpenWithChoice.Default -> stringResource(R.string.ow_default)
    OpenWithChoice.Milaffat -> stringResource(R.string.app_name)
    OpenWithChoice.Ask -> stringResource(R.string.ow_ask)
    is OpenWithChoice.App -> c.app.label
}

@Composable
private fun AppIcon(app: AppTarget) {
    val ctx = LocalContext.current
    val bmp = remember(app) { OpenWith.icon(ctx, app)?.let { runCatching { it.toBitmap(64, 64).asImageBitmap() }.getOrNull() } }
    if (bmp != null) Image(bmp, null, Modifier.size(28.dp)) else Spacer(Modifier.size(28.dp))
}

/** Inställningar → Öppna filer med: välj app för varje filtyp. */
@Composable
fun OpenWithScreen(onBack: () -> Unit) {
    val c = M.colors
    val chosen by OpenWith.state.collectAsStateWithLifecycle()
    var editing by remember { mutableStateOf<String?>(null) }
    Column(Modifier.fillMaxSize().background(c.background).systemBarsPadding()) {
        ScreenTopBar(stringResource(R.string.ow_title), onBack)
        Column(Modifier.fillMaxSize().verticalScroll(rememberScrollState()).padding(horizontal = 16.dp).testTag("ow_list")) {
            Text(stringResource(R.string.ow_info), fontFamily = Inter, fontSize = 14.sp, color = c.textMuted, modifier = Modifier.padding(vertical = 6.dp))
            OpenWithLogic.groupsWith(chosen.keys).forEach { (group, exts) ->
                SectionLabel(stringResource(group), Modifier.padding(top = 14.dp, bottom = 6.dp))
                Column(Modifier.fillMaxWidth().clip(RoundedCornerShape(12.dp)).background(c.card).border(1.dp, c.line, RoundedCornerShape(12.dp))) {
                    exts.forEachIndexed { i, ext ->
                        if (i > 0) SettingDivider()
                        val choice = OpenWithLogic.decode(chosen[ext])
                        Row(
                            Modifier.fillMaxWidth().clickable { editing = ext }.padding(horizontal = 16.dp, vertical = 12.dp).testTag("ow_$ext"),
                            verticalAlignment = Alignment.CenterVertically,
                        ) {
                            Text(".$ext", fontFamily = Inter, fontWeight = FontWeight.Medium, fontSize = 16.sp, color = c.text, modifier = Modifier.weight(1f))
                            if (choice is OpenWithChoice.App) { AppIcon(choice.app); Spacer(Modifier.width(8.dp)) }
                            Text(
                                choiceLabel(choice), fontFamily = Inter, fontSize = 14.sp,
                                color = if (choice == OpenWithChoice.Default) c.textMuted else c.gold,
                                modifier = Modifier.testTag("ow_val_$ext"),
                            )
                        }
                    }
                }
            }
            Spacer(Modifier.height(18.dp))
            OutlinedButton(
                onClick = { OpenWith.reset() }, enabled = chosen.isNotEmpty(),
                modifier = Modifier.fillMaxWidth().height(50.dp).testTag("ow_reset"), shape = RoundedCornerShape(50),
            ) { Text(stringResource(R.string.ow_reset).uppercase(), style = LabelCaps, color = c.text) }
            Spacer(Modifier.height(24.dp))
        }
    }
    editing?.let { ext -> ChoiceDialog(ext) { editing = null } }
}

/** Välj vad som öppnar en filtyp. */
@Composable
private fun ChoiceDialog(ext: String, onDismiss: () -> Unit) {
    val c = M.colors
    val ctx = LocalContext.current
    var apps by remember { mutableStateOf<List<AppTarget>?>(null) }
    LaunchedEffect(ext) { onMain { apps = withContext(Dispatchers.IO) { OpenWith.appsForExt(ctx, ext) } } }
    val current = OpenWith.get(ext)
    fun pick(choice: OpenWithChoice) { OpenWith.set(ext, choice); onDismiss() }
    MDialog(
        onDismissRequest = onDismiss,
        containerColor = c.card,
        modifier = Modifier.testTag("ow_dialog"),
        title = { Text(stringResource(R.string.ow_open_ext, ext), fontFamily = Serif, color = c.text) },
        text = {
            LazyColumn(Modifier.heightIn(max = 420.dp)) {
                item { OptionRow(stringResource(R.string.ow_default_long), current == OpenWithChoice.Default, "ow_opt_default") { pick(OpenWithChoice.Default) } }
                if (OpenWith.milaffatCan(ext)) {
                    item { OptionRow(stringResource(R.string.app_name), current == OpenWithChoice.Milaffat, "ow_opt_milaffat") { pick(OpenWithChoice.Milaffat) } }
                }
                item { OptionRow(stringResource(R.string.ow_ask), current == OpenWithChoice.Ask, "ow_opt_ask") { pick(OpenWithChoice.Ask) } }
                if (apps == null) item { CircularProgressIndicator(color = c.gold, modifier = Modifier.padding(12.dp).size(24.dp)) }
                if (apps?.isEmpty() == true) item { Text(stringResource(R.string.ow_no_apps), color = c.textMuted, fontSize = 13.sp, modifier = Modifier.padding(vertical = 10.dp)) }
                items(apps.orEmpty(), key = { it.pkg + "/" + it.cls }) { a ->
                    OptionRow(a.label, (current as? OpenWithChoice.App)?.app?.let { it.pkg == a.pkg && it.cls == a.cls } == true, "ow_opt_${a.pkg}", icon = { AppIcon(a) }) {
                        pick(OpenWithChoice.App(a))
                    }
                }
            }
        },
        confirmButton = { DialogDismiss(onClick = onDismiss) { Text(stringResource(R.string.action_cancel).uppercase()) } },
    )
}

@Composable
private fun OptionRow(label: String, selected: Boolean, tag: String, icon: (@Composable () -> Unit)? = null, onClick: () -> Unit) {
    val c = M.colors
    Row(
        Modifier.fillMaxWidth().clickable(onClick = onClick).padding(vertical = 10.dp).testTag(tag),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        RadioButton(selected, onClick, colors = RadioButtonDefaults.colors(selectedColor = c.gold))
        icon?.let { it(); Spacer(Modifier.width(10.dp)) }
        Text(label, color = c.text, fontFamily = Inter, fontSize = 15.sp)
    }
}

/**
 * "Öppna med": välj Milaffat eller en app, och om valet ska gälla alltid för filtypen.
 * [onMilaffat] är null när Milaffat inte kan visa filen.
 */
@Composable
fun OpenWithPicker(path: String, onDismiss: () -> Unit, onMilaffat: (() -> Unit)?) {
    val c = M.colors
    val ctx = LocalContext.current
    val file = remember(path) { File(path) }
    val ext = file.extension.lowercase()
    var apps by remember { mutableStateOf<List<AppTarget>?>(null) }
    var always by remember { mutableStateOf(false) }
    var failed by remember { mutableStateOf(false) }
    LaunchedEffect(path) { onMain { apps = withContext(Dispatchers.IO) { OpenWith.appsFor(ctx, file) } } }
    MDialog(
        onDismissRequest = onDismiss,
        containerColor = c.card,
        modifier = Modifier.testTag("ow_picker"),
        title = { Text(file.name, fontFamily = Serif, color = c.text, maxLines = 2) },
        text = {
            Column {
                LazyColumn(Modifier.heightIn(max = 360.dp)) {
                    if (onMilaffat != null) {
                        item {
                            OptionRow(stringResource(R.string.app_name), false, "ow_pick_milaffat") {
                                if (always) OpenWith.set(ext, OpenWithChoice.Milaffat)
                                onMilaffat()
                            }
                        }
                    }
                    if (apps == null) item { CircularProgressIndicator(color = c.gold, modifier = Modifier.padding(12.dp).size(24.dp)) }
                    if (apps?.isEmpty() == true) item { Text(stringResource(R.string.no_app), color = c.textMuted, fontSize = 13.sp) }
                    items(apps.orEmpty(), key = { it.pkg + "/" + it.cls }) { a ->
                        OptionRow(a.label, false, "ow_pick_${a.pkg}", icon = { AppIcon(a) }) {
                            if (OpenWith.launch(ctx, file, a)) {
                                if (always) OpenWith.set(ext, OpenWithChoice.App(a))
                                onDismiss()
                            } else failed = true
                        }
                    }
                }
                if (ext.isNotEmpty()) {
                    Row(
                        Modifier.fillMaxWidth().clickable { always = !always }.padding(top = 8.dp).testTag("ow_always_row"),
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        Checkbox(always, { always = it }, modifier = Modifier.testTag("ow_always"))
                        Text(stringResource(R.string.ow_always, ext), color = c.text, fontFamily = Inter, fontSize = 14.sp)
                    }
                }
                if (failed) Text(stringResource(R.string.no_app), color = MaterialTheme.colorScheme.error, fontSize = 13.sp)
            }
        },
        confirmButton = { DialogDismiss(onClick = onDismiss) { Text(stringResource(R.string.action_cancel).uppercase()) } },
    )
}
