package app.milaffat.ui.files

import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.TextRange
import androidx.compose.ui.text.input.TextFieldValue
import androidx.compose.ui.unit.dp
import androidx.compose.ui.window.DialogProperties
import app.milaffat.R
import app.milaffat.data.AppSettings
import app.milaffat.data.Settings
import app.milaffat.data.SortBy
import app.milaffat.fs.FileOps
import app.milaffat.fs.FsEntry
import app.milaffat.ui.theme.M
import app.milaffat.ui.theme.Serif
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext

@Composable
internal fun DialogTitle(text: String) = Text(text, fontFamily = Serif, color = M.colors.text)

@Composable
fun NameDialog(
    title: String,
    initial: String,
    confirm: String,
    showKindChoice: Boolean = false,
    onDismiss: () -> Unit,
    onConfirm: (name: String, folder: Boolean) -> Unit,
) {
    val dot = initial.lastIndexOf('.')
    var value by remember {
        mutableStateOf(TextFieldValue(initial, TextRange(0, if (dot > 0) dot else initial.length)))
    }
    var folder by remember { mutableStateOf(true) }
    val fr = remember { FocusRequester() }
    LaunchedEffect(Unit) { fr.requestFocus() }
    AlertDialog(
        onDismissRequest = onDismiss,
        containerColor = M.colors.card,
        title = { DialogTitle(title) },
        text = {
            Column {
                if (showKindChoice) {
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        RadioButton(selected = folder, onClick = { folder = true })
                        Text(stringResource(R.string.new_folder), Modifier.clickable { folder = true })
                        Spacer(Modifier.width(12.dp))
                        RadioButton(selected = !folder, onClick = { folder = false })
                        Text(stringResource(R.string.new_file), Modifier.clickable { folder = false })
                    }
                    Spacer(Modifier.height(8.dp))
                }
                OutlinedTextField(
                    value = value,
                    onValueChange = { value = it },
                    singleLine = true,
                    label = { Text(stringResource(R.string.name)) },
                    modifier = Modifier.fillMaxWidth().focusRequester(fr),
                )
            }
        },
        confirmButton = {
            TextButton(
                enabled = value.text.isNotBlank(),
                onClick = { onConfirm(value.text.trim(), folder) },
            ) { Text(confirm) }
        },
        dismissButton = { TextButton(onClick = onDismiss) { Text(stringResource(R.string.action_cancel)) } },
    )
}

@Composable
fun ConfirmDialog(title: String, text: String, confirm: String, onDismiss: () -> Unit, onConfirm: () -> Unit) {
    AlertDialog(
        onDismissRequest = onDismiss,
        containerColor = M.colors.card,
        title = { DialogTitle(title) },
        text = { Text(text, color = M.colors.text) },
        confirmButton = { TextButton(onClick = onConfirm) { Text(confirm) } },
        dismissButton = { TextButton(onClick = onDismiss) { Text(stringResource(R.string.action_cancel)) } },
    )
}

@Composable
fun SortDialog(settings: AppSettings, onDismiss: () -> Unit) {
    val options = listOf(
        SortBy.NAME to R.string.sort_name,
        SortBy.EXTENSION to R.string.sort_ext,
        SortBy.SIZE to R.string.sort_size,
        SortBy.DATE to R.string.sort_date,
    )
    AlertDialog(
        onDismissRequest = onDismiss,
        containerColor = M.colors.card,
        title = { DialogTitle(stringResource(R.string.sort_by)) },
        text = {
            Column {
                options.forEach { (value, label) ->
                    Row(
                        Modifier.fillMaxWidth().clickable { Settings.update { it.copy(sortBy = value) } },
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        RadioButton(selected = settings.sortBy == value, onClick = { Settings.update { it.copy(sortBy = value) } })
                        Text(stringResource(label), color = M.colors.text)
                    }
                }
                HorizontalDivider(Modifier.padding(vertical = 8.dp), color = M.colors.line)
                Row(
                    Modifier.fillMaxWidth().clickable { Settings.update { it.copy(sortReverse = !it.sortReverse) } },
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    Checkbox(checked = settings.sortReverse, onCheckedChange = { v -> Settings.update { it.copy(sortReverse = v) } })
                    Text(stringResource(R.string.sort_reverse), color = M.colors.text)
                }
                Row(
                    Modifier.fillMaxWidth().clickable { Settings.update { it.copy(foldersFirst = !it.foldersFirst) } },
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    Checkbox(checked = settings.foldersFirst, onCheckedChange = { v -> Settings.update { it.copy(foldersFirst = v) } })
                    Text(stringResource(R.string.folders_first), color = M.colors.text)
                }
            }
        },
        confirmButton = { TextButton(onClick = onDismiss) { Text(stringResource(R.string.action_ok)) } },
    )
}

@Composable
fun DetailsDialog(entries: List<FsEntry>, onDismiss: () -> Unit) {
    val ctx = LocalContext.current
    val single = entries.singleOrNull()
    var stats by remember { mutableStateOf<app.milaffat.fs.FolderStats?>(null) }
    LaunchedEffect(entries.map { it.path }) {
        stats = withContext(Dispatchers.IO) {
            if (single != null && single.isDir) app.milaffat.fs.FolderStats.of(single.file)
            else app.milaffat.fs.FolderStats.ofSelection(entries.map { it.file })
        }
    }
    @Composable
    fun counts(folders: Int, files: Int): String {
        val parts = ArrayList<String>()
        parts += if (folders == 1) stringResource(R.string.one_folder) else stringResource(R.string.folders_count, folders)
        parts += if (files == 1) stringResource(R.string.one_file) else stringResource(R.string.files_count, files)
        return parts.joinToString(" · ")
    }
    AlertDialog(
        onDismissRequest = onDismiss,
        containerColor = M.colors.card,
        modifier = Modifier.testTag("details"),
        title = { DialogTitle(single?.name ?: stringResource(R.string.details_selected, entries.size)) },
        text = {
            Column(Modifier.verticalScroll(rememberScrollState()), verticalArrangement = Arrangement.spacedBy(10.dp)) {
                val st = stats
                if (single != null) {
                    DetailLine(stringResource(R.string.details_path), single.path)
                    DetailLine(stringResource(R.string.details_size), if (single.isDir) st?.let { Format.size(ctx, it.bytes) } ?: "…" else Format.size(ctx, single.size))
                    DetailLine(stringResource(R.string.details_modified), Format.fullDate(single.modified))
                    if (single.isDir) {
                        DetailLine(stringResource(R.string.details_direct), st?.let { counts(it.directFolders, it.directFiles) } ?: "…", "details_direct")
                        DetailLine(stringResource(R.string.details_total), st?.let { counts(it.folders, it.files) } ?: "…", "details_total")
                        if (st != null && st.perFolder.isNotEmpty()) {
                            Text(stringResource(R.string.details_per_folder).uppercase(), style = app.milaffat.ui.theme.LabelCaps, color = M.colors.gold)
                            st.perFolder.take(30).forEach { (name, s) ->
                                Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
                                    Text(name, color = M.colors.text, maxLines = 1, overflow = androidx.compose.ui.text.style.TextOverflow.Ellipsis, modifier = Modifier.weight(1f))
                                    Spacer(Modifier.width(8.dp))
                                    Text(
                                        (if (s.files == 1) stringResource(R.string.one_file) else stringResource(R.string.files_count, s.files)) + " · " + Format.size(ctx, s.bytes),
                                        color = M.colors.textMuted, style = MaterialTheme.typography.bodySmall,
                                    )
                                }
                            }
                            if (st.perFolder.size > 30) Text("+${st.perFolder.size - 30}", color = M.colors.textMuted)
                        }
                    }
                } else {
                    DetailLine(stringResource(R.string.details_size), st?.let { Format.size(ctx, it.bytes) } ?: "…")
                    DetailLine(stringResource(R.string.details_total), st?.let { counts(it.folders, it.files) } ?: "…", "details_total")
                    DetailLine(stringResource(R.string.details_location), entries.first().file.parent ?: "")
                    Text(stringResource(R.string.details_items).uppercase(), style = app.milaffat.ui.theme.LabelCaps, color = M.colors.gold)
                    entries.take(30).forEach { e ->
                        Row(Modifier.fillMaxWidth()) {
                            Text(e.name, color = M.colors.text, maxLines = 1, overflow = androidx.compose.ui.text.style.TextOverflow.Ellipsis, modifier = Modifier.weight(1f))
                            Spacer(Modifier.width(8.dp))
                            Text(if (e.isDir) folderSummary(e) else Format.size(ctx, e.size), color = M.colors.textMuted, style = MaterialTheme.typography.bodySmall)
                        }
                    }
                    if (entries.size > 30) Text("+${entries.size - 30}", color = M.colors.textMuted)
                }
            }
        },
        confirmButton = { TextButton(onClick = onDismiss) { Text(stringResource(R.string.action_ok)) } },
    )
}

@Composable
private fun DetailLine(label: String, value: String, tag: String = "") {
    Column(if (tag.isNotEmpty()) Modifier.testTag(tag) else Modifier) {
        Text(label.uppercase(), style = app.milaffat.ui.theme.LabelCaps, color = M.colors.gold)
        Text(value, color = M.colors.text)
    }
}

@Composable
fun ProgressDialog(p: OpProgress, onCancel: () -> Unit) {
    AlertDialog(
        onDismissRequest = {},
        properties = DialogProperties(dismissOnBackPress = false, dismissOnClickOutside = false),
        containerColor = M.colors.card,
        title = { DialogTitle(stringResource(p.title)) },
        text = {
            Column {
                Text(p.name, color = M.colors.textMuted, maxLines = 1)
                Spacer(Modifier.height(12.dp))
                LinearProgressIndicator(
                    progress = { p.fraction },
                    modifier = Modifier.fillMaxWidth(),
                    color = M.colors.gold,
                    trackColor = M.colors.line,
                )
            }
        },
        confirmButton = { TextButton(onClick = onCancel) { Text(stringResource(R.string.action_cancel)) } },
    )
}

@Composable
fun ArchiveDialog(
    name: String,
    onDismiss: () -> Unit,
    onShowContents: () -> Unit,
    onUnpackHere: () -> Unit,
    onUnpackOther: () -> Unit,
    onOpenExternal: () -> Unit,
) {
    AlertDialog(
        onDismissRequest = onDismiss,
        containerColor = M.colors.card,
        title = { DialogTitle(name) },
        text = {
            Column {
                listOf(
                    R.string.arc_show_contents to onShowContents,
                    R.string.unpack_here to onUnpackHere,
                    R.string.unpack_other to onUnpackOther,
                    R.string.open_external to onOpenExternal,
                ).forEach { (label, action) ->
                    Text(
                        stringResource(label),
                        color = M.colors.text,
                        modifier = Modifier.fillMaxWidth().clickable(onClick = action).padding(vertical = 14.dp).testTag("arc_menu_$label"),
                    )
                    HorizontalDivider(color = M.colors.line)
                }
            }
        },
        confirmButton = { TextButton(onClick = onDismiss) { Text(stringResource(R.string.action_cancel)) } },
    )
}
