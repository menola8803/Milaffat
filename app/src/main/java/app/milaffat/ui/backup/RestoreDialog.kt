package app.milaffat.ui.backup

import androidx.activity.compose.BackHandler
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.outlined.ArrowBack
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties
import app.milaffat.R
import app.milaffat.ui.components.onMain
import app.milaffat.backup.BackupJob
import app.milaffat.backup.Backups
import app.milaffat.backup.Conflict
import app.milaffat.backup.LocalRestore
import app.milaffat.backup.RemoteRestore
import app.milaffat.backup.RestoreFile
import app.milaffat.backup.RestoreFmt
import app.milaffat.backup.RestoreResult
import app.milaffat.backup.RestoreSource
import app.milaffat.backup.Restorer
import app.milaffat.net.ConnStore
import app.milaffat.net.RemoteFs
import app.milaffat.ui.components.CircleButton
import app.milaffat.ui.components.FastScrollbar
import app.milaffat.ui.components.FileBadge
import app.milaffat.ui.components.FolderGlyph
import app.milaffat.ui.components.FolderPickerDialog
import app.milaffat.ui.components.LocalFolders
import app.milaffat.ui.components.MiddleText
import app.milaffat.ui.components.SectionLabel
import app.milaffat.ui.files.Format
import app.milaffat.ui.theme.Inter
import app.milaffat.ui.theme.LabelCaps
import app.milaffat.ui.theme.M
import app.milaffat.ui.theme.Serif
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.io.File
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

private enum class RestoreTo { ORIGINAL, NEW_FOLDER, PICKED }

private fun stampLabel(stamp: String): String =
    SimpleDateFormat("d MMM HH:mm", Locale.getDefault()).format(Date(RestoreFmt.time(stamp)))

/** Återställ från en backup: välj datum, filer eller mappar, version per fil och vart det ska. */
@Composable
internal fun RestoreDialog(job: BackupJob, onDismiss: () -> Unit) {
    val c = M.colors
    val ctx = LocalContext.current
    val scope = rememberCoroutineScope()
    var source by remember { mutableStateOf<RestoreSource?>(null) }
    var error by remember { mutableStateOf<String?>(null) }
    LaunchedEffect(job.id) { onMain {
        val r = withContext(Dispatchers.IO) {
            runCatching {
                if (job.isRemote) {
                    val conn = ConnStore.get(job.connId) ?: throw IllegalStateException(ctx.getString(R.string.bk_no_conn))
                    RemoteRestore(RemoteFs.connect(conn), job.targetPath)
                } else LocalRestore(Backups.localTargetDir(ctx, job))
            }
        }
        r.onSuccess { source = it }.onFailure { error = it.message ?: it.javaClass.simpleName }
    } }
    DisposableEffect(Unit) { onDispose { runCatching { source?.close() } } }

    var stamp by remember { mutableStateOf<String?>(null) }
    var files by remember { mutableStateOf<List<RestoreFile>?>(null) }
    LaunchedEffect(source, stamp) { onMain {
        val s = source ?: return@onMain
        files = null
        val r = withContext(Dispatchers.IO) { runCatching { s.snapshot(stamp) } }
        files = r.getOrDefault(emptyList())
        r.exceptionOrNull()?.let { error = it.message }
    } }
    var dir by remember { mutableStateOf("") }
    val selected = remember { mutableStateListOf<String>() }
    // Vald version per fil ("" = senaste); saknas = den som gäller för valt datum
    val versionChoice = remember { mutableStateMapOf<String, String>() }
    var to by remember { mutableStateOf(RestoreTo.ORIGINAL) }
    var picked by remember { mutableStateOf<String?>(null) }
    var picking by remember { mutableStateOf(false) }
    var conflict by remember { mutableStateOf(Conflict.KEEP_BOTH) }
    var busy by remember { mutableStateOf(false) }
    var result by remember { mutableStateOf<RestoreResult?>(null) }
    var versionMenu by remember { mutableStateOf<String?>(null) }

    val all = files.orEmpty()
    val chosen = remember(all, selected.toList()) { Restorer.selectedFiles(all, selected.toSet()) }
    val srcDir = File(job.source)
    val newFolder = File(srcDir.parentFile ?: srcDir, ctx.getString(R.string.bk_restored_folder, srcDir.name, SimpleDateFormat("yyyy-MM-dd", Locale.ROOT).format(Date())))
    val dest = when (to) {
        RestoreTo.ORIGINAL -> srcDir
        RestoreTo.NEW_FOLDER -> newFolder
        RestoreTo.PICKED -> picked?.let { File(it) }
    }
    val goUp: () -> Unit = { if (dir.isEmpty()) onDismiss() else dir = dir.substringBeforeLast('/', "") }

    Dialog(onDismissRequest = onDismiss, properties = DialogProperties(usePlatformDefaultWidth = false)) {
        BackHandler(onBack = goUp)
        Column(Modifier.fillMaxSize().background(c.background).systemBarsPadding().testTag("rs_dialog")) {
            Row(Modifier.fillMaxWidth().padding(horizontal = 12.dp, vertical = 8.dp), verticalAlignment = Alignment.CenterVertically) {
                CircleButton(Icons.AutoMirrored.Outlined.ArrowBack, stringResource(R.string.action_back), onClick = goUp)
                Spacer(Modifier.width(14.dp))
                Column(Modifier.weight(1f)) {
                    Text(stringResource(R.string.bk_restore), fontFamily = Serif, fontSize = 24.sp, color = c.text)
                    Text(stringResource(R.string.bk_restore_from_job, job.name), fontFamily = Inter, fontSize = 13.sp, color = c.textMuted, maxLines = 1)
                }
            }
            val s = source
            if (error != null && s == null) {
                Text(stringResource(R.string.operation_failed, error!!), color = c.textMuted, modifier = Modifier.padding(20.dp).testTag("rs_error"))
                return@Column
            }
            // Från backup: senaste eller ett äldre datum
            SectionLabel(stringResource(R.string.bk_restore_from), Modifier.padding(horizontal = 18.dp))
            Row(Modifier.horizontalScroll(rememberScrollState()).padding(horizontal = 16.dp, vertical = 8.dp), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                Chip(stringResource(R.string.bk_latest), stamp == null, "rs_stamp_latest") { stamp = null; versionChoice.clear() }
                s?.stamps.orEmpty().forEach { st -> Chip(stampLabel(st), stamp == st, "rs_stamp_$st") { stamp = st; versionChoice.clear() } }
            }
            SectionLabel(
                stringResource(R.string.bk_restore_what, chosen.size, Format.size(ctx, chosen.sumOf { it.size })),
                Modifier.padding(horizontal = 18.dp).testTag("rs_count"),
            )
            MiddleText("/" + dir, TextStyle(fontFamily = Inter, fontSize = 13.sp), c.textMuted, Modifier.padding(horizontal = 18.dp, vertical = 4.dp).testTag("rs_path"))
            Box(Modifier.weight(1f)) {
                if (files == null) CircularProgressIndicator(color = c.gold, modifier = Modifier.align(Alignment.Center))
                val (dirs, direct) = remember(all, dir) { Restorer.children(all, dir) }
                val list = rememberLazyListState()
                LazyColumn(state = list, modifier = Modifier.fillMaxSize().testTag("rs_list")) {
                    items(dirs, key = { "d/$it" }) { name ->
                        val rel = if (dir.isEmpty()) name else "$dir/$name"
                        val on = rel in selected || selected.any { rel.startsWith("$it/") }
                        RestoreRow(
                            name, on, "rs_item_$name",
                            onCheck = { if (rel in selected) selected.remove(rel) else { selected.removeAll { it.startsWith("$rel/") }; selected.add(rel) } },
                            onOpen = { dir = rel },
                            icon = { FolderGlyph(26.dp) },
                            info = stringResource(R.string.arc_files_count, all.count { it.rel.startsWith("$rel/") }),
                        )
                    }
                    items(direct, key = { "f/" + it.rel }) { f ->
                        val name = f.rel.substringAfterLast('/')
                        val on = f.rel in selected || selected.any { f.rel.startsWith("$it/") }
                        val chosenVersion = versionChoice[f.rel]
                        RestoreRow(
                            name, on, "rs_item_$name",
                            onCheck = { if (f.rel in selected) selected.remove(f.rel) else selected.add(f.rel) },
                            onOpen = null,
                            icon = { FileBadge(name.substringAfterLast('.', "").lowercase(), 26.dp) },
                            info = listOfNotNull(Format.size(ctx, f.size), if (f.deleted) stringResource(R.string.bk_deleted) else null).joinToString(" · "),
                            trailing = {
                                if (f.versions.isNotEmpty()) {
                                    Box {
                                        Text(
                                            when (chosenVersion) {
                                                null -> stringResource(R.string.bk_versions_n, f.versions.size + if (f.deleted) 0 else 1)
                                                "" -> stringResource(R.string.bk_latest)
                                                else -> stampLabel(chosenVersion)
                                            },
                                            color = c.gold, fontSize = 12.sp, fontFamily = Inter,
                                            modifier = Modifier.clip(RoundedCornerShape(4.dp)).border(1.dp, c.gold, RoundedCornerShape(4.dp))
                                                .clickable { versionMenu = f.rel }.padding(horizontal = 8.dp, vertical = 4.dp).testTag("rs_ver_$name"),
                                        )
                                        DropdownMenu(expanded = versionMenu == f.rel, onDismissRequest = { versionMenu = null }) {
                                            if (!f.deleted) DropdownMenuItem(
                                                text = { Text(stringResource(R.string.bk_latest)) },
                                                onClick = { versionChoice[f.rel] = ""; versionMenu = null },
                                                modifier = Modifier.testTag("rs_ver_latest"),
                                            )
                                            f.versions.forEach { v ->
                                                DropdownMenuItem(
                                                    text = { Text(stampLabel(v)) },
                                                    onClick = { versionChoice[f.rel] = v; versionMenu = null; if (f.rel !in selected) selected.add(f.rel) },
                                                    modifier = Modifier.testTag("rs_ver_$v"),
                                                )
                                            }
                                        }
                                    }
                                }
                            },
                        )
                    }
                }
                FastScrollbar(list, modifier = Modifier.align(Alignment.CenterEnd).fillMaxHeight(), tag = "rs_scrollbar")
            }
            // Vart
            SectionLabel(stringResource(R.string.bk_restore_to), Modifier.padding(horizontal = 18.dp, vertical = 4.dp))
            Row(Modifier.horizontalScroll(rememberScrollState()).padding(horizontal = 16.dp), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                Chip(stringResource(R.string.bk_to_original), to == RestoreTo.ORIGINAL, "rs_to_orig") { to = RestoreTo.ORIGINAL }
                Chip(stringResource(R.string.bk_to_new), to == RestoreTo.NEW_FOLDER, "rs_to_new") { to = RestoreTo.NEW_FOLDER }
                Chip(picked?.let { File(it).name } ?: stringResource(R.string.pick_folder_short), to == RestoreTo.PICKED, "rs_to_pick") { picking = true }
            }
            Row(Modifier.horizontalScroll(rememberScrollState()).padding(horizontal = 16.dp, vertical = 8.dp), horizontalArrangement = Arrangement.spacedBy(8.dp), verticalAlignment = Alignment.CenterVertically) {
                Text(stringResource(R.string.bk_if_exists), fontFamily = Inter, fontSize = 13.sp, color = c.textMuted)
                Chip(stringResource(R.string.bk_keep_both), conflict == Conflict.KEEP_BOTH, "rs_keep_both") { conflict = Conflict.KEEP_BOTH }
                Chip(stringResource(R.string.bk_overwrite), conflict == Conflict.OVERWRITE, "rs_overwrite") { conflict = Conflict.OVERWRITE }
                Chip(stringResource(R.string.bk_skip), conflict == Conflict.SKIP, "rs_skip") { conflict = Conflict.SKIP }
            }
            result?.let { r ->
                Text(
                    stringResource(R.string.bk_restored, r.restored, r.skipped) + (r.error?.let { "\n$it" } ?: ""),
                    color = if (r.failed == 0) c.gold else MaterialTheme.colorScheme.error, fontFamily = Inter, fontSize = 14.sp,
                    modifier = Modifier.padding(horizontal = 18.dp).testTag("rs_done"),
                )
            }
            Button(
                onClick = {
                    val src = s ?: return@Button
                    val d = dest ?: return@Button
                    val list = chosen
                    busy = true; result = null
                    scope.launch {
                        result = withContext(Dispatchers.IO) {
                            Restorer.restore(src, list, d, conflict, versionFor = { f ->
                                when (val v = versionChoice[f.rel]) {
                                    null -> (src as? LocalRestore)?.versionAt(f.rel, stamp)
                                    "" -> null
                                    else -> v
                                }
                            })
                        }
                        busy = false
                    }
                },
                enabled = !busy && chosen.isNotEmpty() && dest != null && s != null,
                modifier = Modifier.fillMaxWidth().padding(16.dp).height(52.dp).testTag("rs_go"), shape = RoundedCornerShape(50),
                colors = ButtonDefaults.buttonColors(containerColor = c.gold),
            ) {
                if (busy) CircularProgressIndicator(Modifier.size(20.dp), color = c.background, strokeWidth = 2.dp)
                else Text(stringResource(R.string.bk_restore_go, chosen.size).uppercase(), style = LabelCaps, color = c.background)
            }
        }
        if (picking) {
            val root = android.os.Environment.getExternalStorageDirectory().path
            FolderPickerDialog(
                remember { LocalFolders(root, ctx.getString(R.string.bk_phone)) }, srcDir.parent ?: root,
                stringResource(R.string.pick_this_folder), onDismiss = { picking = false },
            ) { p -> picked = p; to = RestoreTo.PICKED; picking = false }
        }
    }
}

@Composable
private fun RestoreRow(
    name: String, on: Boolean, tag: String, onCheck: () -> Unit, onOpen: (() -> Unit)?,
    icon: @Composable () -> Unit, info: String, trailing: (@Composable () -> Unit)? = null,
) {
    val c = M.colors
    Row(
        Modifier.fillMaxWidth().background(if (on) c.surface else Color.Transparent)
            .clickable { if (onOpen != null) onOpen() else onCheck() }
            .padding(horizontal = 10.dp, vertical = 4.dp).testTag(tag),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Checkbox(on, { onCheck() }, modifier = Modifier.testTag("rs_check_$name"))
        Box(Modifier.size(32.dp), contentAlignment = Alignment.Center) { icon() }
        Spacer(Modifier.width(10.dp))
        Column(Modifier.weight(1f)) {
            MiddleText(name, TextStyle(fontFamily = Inter, fontSize = 15.sp), c.text)
            Text(info, fontFamily = Inter, fontSize = 12.sp, color = c.textMuted)
        }
        trailing?.invoke()
    }
    HorizontalDivider(color = c.line)
}
