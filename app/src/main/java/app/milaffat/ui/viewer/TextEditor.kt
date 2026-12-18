package app.milaffat.ui.viewer

import app.milaffat.ui.components.MDialog
import app.milaffat.ui.components.DialogConfirm
import app.milaffat.ui.components.DialogDismiss
import android.widget.Toast
import androidx.activity.compose.BackHandler
import androidx.compose.foundation.background
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.outlined.WrapText
import androidx.compose.material.icons.outlined.Close
import androidx.compose.material.icons.outlined.Save
import androidx.compose.material.icons.outlined.Search
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.TextRange
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.input.TextFieldValue
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextDirection
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import app.milaffat.R
import app.milaffat.ui.components.ScreenTopBar
import app.milaffat.ui.theme.LabelCaps
import app.milaffat.ui.theme.M
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.io.File

private const val MAX_EDIT_BYTES = 2L * 1024 * 1024

/** Textredigerare för txt, json, xml, yaml, ini, conf, log m.fl. Radnummer, sök och ersätt. */
@Composable
fun TextEditorScreen(path: String, onBack: () -> Unit) {
    val c = M.colors
    val ctx = LocalContext.current
    val scope = rememberCoroutineScope()
    val file = remember(path) { File(path) }
    var value by remember { mutableStateOf<TextFieldValue?>(null) }
    var original by remember { mutableStateOf("") }
    var readOnly by remember { mutableStateOf(false) }
    var wrap by remember { mutableStateOf(false) }
    var findOpen by remember { mutableStateOf(false) }
    var query by remember { mutableStateOf("") }
    var replacement by remember { mutableStateOf("") }
    var askSave by remember { mutableStateOf(false) }

    LaunchedEffect(path) {
        val (text, ro) = withContext(Dispatchers.IO) {
            val len = file.length()
            if (len > MAX_EDIT_BYTES) {
                val bytes = file.inputStream().use { s -> ByteArray(MAX_EDIT_BYTES.toInt()).also { s.read(it) } }
                String(bytes, Charsets.UTF_8) to true
            } else {
                file.readText(Charsets.UTF_8) to !file.canWrite()
            }
        }
        original = text
        readOnly = ro
        value = TextFieldValue(text)
    }

    val dirty = value != null && value!!.text != original

    fun save(then: (() -> Unit)? = null) {
        val text = value?.text ?: return
        scope.launch {
            val ok = withContext(Dispatchers.IO) { runCatching { file.writeText(text, Charsets.UTF_8) }.isSuccess }
            if (ok) {
                original = text
                Toast.makeText(ctx, R.string.editor_saved, Toast.LENGTH_SHORT).show()
                then?.invoke()
            } else {
                Toast.makeText(ctx, ctx.getString(R.string.operation_failed, file.name), Toast.LENGTH_SHORT).show()
            }
        }
    }

    fun findNext() {
        val v = value ?: return
        if (query.isEmpty()) return
        var i = v.text.indexOf(query, v.selection.max, ignoreCase = true)
        if (i < 0) i = v.text.indexOf(query, 0, ignoreCase = true)
        if (i >= 0) value = v.copy(selection = TextRange(i, i + query.length))
    }

    BackHandler {
        if (dirty) askSave = true else onBack()
    }

    Column(Modifier.fillMaxSize().background(c.background).systemBarsPadding().imePadding()) {
        ScreenTopBar(file.name + if (dirty) " •" else "", onBack = { if (dirty) askSave = true else onBack() }) {
            IconButton(onClick = { findOpen = !findOpen }) { Icon(Icons.Outlined.Search, stringResource(R.string.editor_find), tint = c.text) }
            IconButton(onClick = { wrap = !wrap }) {
                Icon(Icons.AutoMirrored.Outlined.WrapText, stringResource(R.string.editor_wrap), tint = if (wrap) c.gold else c.text)
            }
            if (!readOnly) {
                IconButton(onClick = { save() }, enabled = dirty) {
                    Icon(Icons.Outlined.Save, stringResource(R.string.editor_save), tint = if (dirty) c.gold else c.textMuted)
                }
            }
        }
        if (readOnly && file.length() > MAX_EDIT_BYTES) {
            Text(stringResource(R.string.editor_readonly), color = c.textMuted, fontSize = 13.sp, modifier = Modifier.padding(horizontal = 16.dp))
        }
        if (findOpen) {
            Column(Modifier.fillMaxWidth().background(c.surface).padding(horizontal = 12.dp, vertical = 6.dp)) {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    OutlinedTextField(
                        query, { query = it }, singleLine = true,
                        placeholder = { Text(stringResource(R.string.editor_find)) },
                        modifier = Modifier.weight(1f),
                    )
                    TextButton(onClick = { findNext() }) { Text(stringResource(R.string.editor_next)) }
                    IconButton(onClick = { findOpen = false }) { Icon(Icons.Outlined.Close, null, tint = c.textMuted) }
                }
                if (!readOnly) {
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        OutlinedTextField(
                            replacement, { replacement = it }, singleLine = true,
                            placeholder = { Text(stringResource(R.string.editor_replace)) },
                            modifier = Modifier.weight(1f),
                        )
                        TextButton(onClick = {
                            val v = value ?: return@TextButton
                            if (query.isEmpty()) return@TextButton
                            val count = Regex(Regex.escape(query), RegexOption.IGNORE_CASE).findAll(v.text).count()
                            value = v.copy(text = v.text.replace(query, replacement, ignoreCase = true), selection = TextRange(0))
                            Toast.makeText(ctx, ctx.getString(R.string.editor_replaced, count), Toast.LENGTH_SHORT).show()
                        }) { Text(stringResource(R.string.editor_replace_all)) }
                    }
                }
            }
        }

        val v = value
        if (v == null) {
            Box(Modifier.fillMaxSize(), contentAlignment = Alignment.Center) { CircularProgressIndicator(color = c.gold) }
        } else {
            val style = TextStyle(
                fontFamily = FontFamily.Monospace,
                fontSize = 14.sp,
                lineHeight = 20.sp,
                color = c.text,
                textDirection = TextDirection.Content,
            )
            val lines = remember(v.text) { v.text.count { it == '\n' } + 1 }
            val vScroll = rememberScrollState()
            Text(
                stringResource(R.string.editor_lines, lines).uppercase(),
                style = LabelCaps, color = c.gold,
                modifier = Modifier.padding(horizontal = 16.dp, vertical = 4.dp),
            )
            var textScale by remember { mutableFloatStateOf(1f) }
            TextZoomProbe.value = textScale
            // Nypet ligger utanför den skalade texten: annars startar gesten om varje gång storleken ändras.
            Box(
                Modifier
                    .fillMaxSize()
                    .testTag("text_zoom")
                    .pinchTextZoom({ textScale }, { textScale = it; TextZoomProbe.value = it }),
            ) {
            ScaledText(textScale) {
            Row(Modifier.fillMaxSize().verticalScroll(vScroll)) {
                if (!wrap) {
                    // Radnummer (bara utan radbrytning, då hamnar de rätt)
                    Text(
                        (1..lines).joinToString("\n"),
                        style = style.copy(color = c.textMuted, textAlign = TextAlign.End),
                        modifier = Modifier.background(c.surface).padding(horizontal = 8.dp),
                    )
                }
                val fieldModifier = if (wrap) Modifier.fillMaxWidth() else Modifier.horizontalScroll(rememberScrollState())
                Box(Modifier.weight(1f).then(fieldModifier).padding(horizontal = 10.dp)) {
                    BasicTextField(
                        value = v,
                        onValueChange = { if (!readOnly) value = it },
                        readOnly = readOnly,
                        textStyle = style,
                        cursorBrush = SolidColor(c.gold),
                        modifier = if (wrap) Modifier.fillMaxWidth() else Modifier.widthIn(min = 400.dp),
                    )
                }
            }
            }
            }
        }
    }

    if (askSave) {
        MDialog(
            onDismissRequest = { askSave = false },
            containerColor = c.card,
            title = { Text(stringResource(R.string.editor_unsaved_title)) },
            text = { Text(stringResource(R.string.editor_unsaved_text)) },
            confirmButton = { DialogConfirm(onClick = { askSave = false; save(onBack) }) { Text(stringResource(R.string.editor_save).uppercase()) } },
            dismissButton = { DialogDismiss(onClick = { askSave = false; onBack() }) { Text(stringResource(R.string.editor_discard).uppercase()) } },
        )
    }
}
