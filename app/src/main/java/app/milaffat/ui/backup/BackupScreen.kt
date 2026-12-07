package app.milaffat.ui.backup

import android.os.Environment
import androidx.activity.compose.BackHandler
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.outlined.ArrowBack
import androidx.compose.material.icons.outlined.Add
import androidx.compose.material.icons.outlined.Close
import androidx.compose.material.icons.outlined.Folder
import androidx.compose.material.icons.outlined.Image
import androidx.compose.material.icons.outlined.MusicNote
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import app.milaffat.R
import app.milaffat.backup.BackupJob
import app.milaffat.backup.BackupMode
import app.milaffat.backup.BackupStore
import app.milaffat.backup.Backups
import app.milaffat.backup.Repeat
import app.milaffat.backup.Schedule
import app.milaffat.net.ConnStore
import app.milaffat.ui.components.CircleButton
import app.milaffat.ui.components.SectionLabel
import app.milaffat.ui.files.Format
import app.milaffat.ui.theme.Inter
import app.milaffat.ui.theme.LabelCaps
import app.milaffat.ui.theme.M
import app.milaffat.ui.theme.Serif
import java.io.File
import java.text.SimpleDateFormat
import java.util.Calendar
import java.util.Date
import java.util.Locale

private val Navy = Color(0xFF14233A)
private val Red = Color(0xFFC0392B)

private fun root() = Environment.getExternalStorageDirectory()

private fun iconFor(source: String): ImageVector {
    val n = File(source).name.lowercase()
    return when {
        n == "dcim" || n == "pictures" || n == "camera" -> Icons.Outlined.Image
        n == "music" || n == "musik" -> Icons.Outlined.MusicNote
        else -> Icons.Outlined.Folder
    }
}

private fun hm(h: Int) = "%02d:00".format(h)

private fun dayName(day: Int): String {
    val c = Calendar.getInstance().apply { set(Calendar.DAY_OF_WEEK, day) }
    return SimpleDateFormat("EEEE", Locale.getDefault()).format(c.time)
}

@Composable
private fun scheduleText(j: BackupJob): String = when (j.repeat) {
    Repeat.MANUAL -> stringResource(R.string.bk_manual)
    Repeat.DAILY -> stringResource(R.string.bk_daily_at, hm(j.hour))
    Repeat.WEEKLY -> stringResource(R.string.bk_weekly_at, dayName(j.day), hm(j.hour))
}

@Composable
private fun targetText(j: BackupJob): String {
    if (!j.isRemote) return j.targetPath.removePrefix(root().path + "/")
    val conn = ConnStore.get(j.connId)
    return (conn?.name ?: "?") + if (j.targetPath.isNotEmpty()) " · /" + j.targetPath.trim('/') else ""
}

private fun whenText(t: Long): String {
    val now = Calendar.getInstance()
    val c = Calendar.getInstance().apply { timeInMillis = t }
    val sameDay = now.get(Calendar.YEAR) == c.get(Calendar.YEAR) && now.get(Calendar.DAY_OF_YEAR) == c.get(Calendar.DAY_OF_YEAR)
    return SimpleDateFormat(if (sameDay) "HH:mm" else "EEE HH:mm", Locale.getDefault()).format(Date(t))
}

@Composable
fun BackupScreen(onBack: () -> Unit) {
    val c = M.colors
    val ctx = LocalContext.current
    val jobs by BackupStore.jobs.collectAsStateWithLifecycle()
    val runs by BackupStore.runs.collectAsStateWithLifecycle()
    val running by BackupStore.running.collectAsStateWithLifecycle()
    var expanded by remember { mutableStateOf(jobs.firstOrNull()?.id) }
    var editing by remember { mutableStateOf<BackupJob?>(null) }
    var adding by remember { mutableStateOf(false) }
    var history by remember { mutableStateOf(false) }
    BackHandler { onBack() }

    Column(Modifier.fillMaxSize().background(c.background).systemBarsPadding()) {
        Row(Modifier.fillMaxWidth().padding(horizontal = 12.dp, vertical = 8.dp), verticalAlignment = Alignment.CenterVertically) {
            CircleButton(Icons.AutoMirrored.Outlined.ArrowBack, stringResource(R.string.action_back), onClick = onBack)
            Spacer(Modifier.width(14.dp))
            Column(Modifier.weight(1f)) {
                Text(stringResource(R.string.bk_title), fontFamily = Serif, fontWeight = FontWeight.Bold, fontSize = 26.sp, color = c.text, maxLines = 1, overflow = TextOverflow.Ellipsis)
                val last = jobs.maxOfOrNull { it.lastRun } ?: 0L
                Text(
                    stringResource(R.string.bk_jobs, jobs.size) + if (last > 0) " · " + stringResource(R.string.bk_last, whenText(last)) else "",
                    fontFamily = Inter, fontSize = 14.sp, color = c.textMuted,
                )
            }
            CircleButton(Icons.Outlined.Add, stringResource(R.string.bk_add), modifier = Modifier.testTag("bk_add")) { adding = true }
        }
        LazyColumn(Modifier.weight(1f).testTag("bk_list"), contentPadding = PaddingValues(horizontal = 14.dp, vertical = 6.dp)) {
            if (jobs.isEmpty()) {
                item {
                    Text(
                        stringResource(R.string.bk_empty), fontFamily = Inter, fontSize = 15.sp, color = c.textMuted,
                        modifier = Modifier.fillMaxWidth().padding(vertical = 32.dp, horizontal = 12.dp).testTag("bk_empty"),
                    )
                }
            }
            items(jobs, key = { it.id }) { j ->
                JobCard(j, expanded == j.id, j.id in running, onToggleExpand = { expanded = if (expanded == j.id) null else j.id }, onEdit = { editing = j })
                Spacer(Modifier.height(8.dp))
            }
            if (runs.isNotEmpty()) {
                item {
                    Spacer(Modifier.height(10.dp))
                    SectionLabel(stringResource(R.string.bk_recent), Modifier.padding(start = 6.dp, bottom = 4.dp))
                }
                items(runs.take(3)) { r -> RunRow(r) }
            }
        }
        Row(Modifier.fillMaxWidth().padding(16.dp), horizontalArrangement = Arrangement.spacedBy(12.dp)) {
            OutlinedButton(onClick = { history = true }, modifier = Modifier.weight(1f).height(52.dp), shape = RoundedCornerShape(50)) {
                Text(stringResource(R.string.bk_history).uppercase(), style = LabelCaps, color = c.text)
            }
            Button(
                onClick = {
                    val list = expanded?.let { id -> jobs.filter { it.id == id } } ?: jobs.filter { it.enabled }
                    list.forEach { Backups.runManual(ctx, it) }
                },
                enabled = jobs.isNotEmpty(),
                modifier = Modifier.weight(1f).height(52.dp).testTag("bk_run"), shape = RoundedCornerShape(50),
                colors = ButtonDefaults.buttonColors(containerColor = Navy),
            ) { Text(stringResource(R.string.bk_run_now).uppercase(), style = LabelCaps, color = Color.White) }
        }
    }

    if (adding || editing != null) {
        JobEditor(editing, onDismiss = { adding = false; editing = null }) { job, changedTarget ->
            if (changedTarget) BackupStore.resetState(job.id)
            BackupStore.save(job)
            Backups.schedule(ctx, job)
            expanded = job.id
            adding = false; editing = null
        }
    }
    if (history) {
        Dialog(onDismissRequest = { history = false }) {
            Column(Modifier.clip(RoundedCornerShape(14.dp)).background(c.card).padding(16.dp).heightIn(max = 520.dp)) {
                Text(stringResource(R.string.bk_history), fontFamily = Serif, fontSize = 22.sp, color = c.text)
                Spacer(Modifier.height(8.dp))
                if (runs.isEmpty()) Text(stringResource(R.string.bk_no_runs), color = c.textMuted)
                LazyColumn { items(runs) { RunRow(it) } }
            }
        }
    }
}

@Composable
private fun RunRow(r: app.milaffat.backup.BackupRun) {
    val c = M.colors
    val ctx = LocalContext.current
    Column {
        Row(Modifier.fillMaxWidth().padding(horizontal = 6.dp, vertical = 12.dp).testTag("bk_run_row"), verticalAlignment = Alignment.CenterVertically) {
            Box(Modifier.size(9.dp).clip(CircleShape).background(if (r.error == null) c.gold else Red))
            Spacer(Modifier.width(12.dp))
            Text(
                r.name + " · " + (r.error ?: stringResource(R.string.bk_files, r.copied, Format.size(ctx, r.bytes))),
                fontFamily = Inter, fontSize = 15.sp, color = c.text, maxLines = 1, overflow = TextOverflow.Ellipsis, modifier = Modifier.weight(1f),
            )
            Text(whenText(r.time), fontFamily = Inter, fontSize = 14.sp, color = c.textMuted)
        }
        HorizontalDivider(color = c.line)
    }
}

@Composable
private fun JobCard(j: BackupJob, expanded: Boolean, running: Boolean, onToggleExpand: () -> Unit, onEdit: () -> Unit) {
    val c = M.colors
    val ctx = LocalContext.current
    val status = when {
        running -> stringResource(R.string.bk_running_now)
        !j.enabled -> stringResource(R.string.bk_paused)
        j.lastError != null && j.lastRun > 0 -> j.lastError
        j.lastRun > 0 -> stringResource(R.string.bk_done_at, whenText(j.lastRun), j.lastCopied, Format.size(ctx, j.lastBytes))
        else -> Schedule.next(j.repeat, j.hour, j.day, System.currentTimeMillis())?.let { stringResource(R.string.bk_next, whenText(it)) }
            ?: stringResource(R.string.bk_manual)
    }
    val shape = RoundedCornerShape(10.dp)
    Column(
        Modifier.fillMaxWidth().clip(shape)
            .then(if (expanded) Modifier.background(c.card).border(1.dp, c.line, shape).drawBehind { drawRect(c.gold, size = size.copy(height = 3.dp.toPx())) } else Modifier)
            .testTag("bk_job_${j.name}"),
    ) {
        Row(Modifier.fillMaxWidth().clickable(onClick = onToggleExpand).padding(14.dp), verticalAlignment = Alignment.CenterVertically) {
            Box(Modifier.size(54.dp).border(1.5.dp, c.gold, CircleShape), contentAlignment = Alignment.Center) {
                Icon(iconFor(j.source), null, tint = c.gold)
            }
            Spacer(Modifier.width(14.dp))
            Column(Modifier.weight(1f)) {
                Text(j.name, fontFamily = Inter, fontWeight = FontWeight.SemiBold, fontSize = 18.sp, color = c.text, maxLines = 1, overflow = TextOverflow.Ellipsis)
                Text(File(j.source).name + " · " + targetText(j), fontFamily = Inter, fontSize = 14.sp, color = c.textMuted, maxLines = 1, overflow = TextOverflow.Ellipsis)
                Text(
                    status, fontFamily = Inter, fontWeight = FontWeight.SemiBold, fontSize = 14.sp,
                    color = if (j.lastError != null && !running && j.enabled) Red else c.gold, maxLines = 2, overflow = TextOverflow.Ellipsis,
                    modifier = Modifier.testTag("bk_status_${j.name}"),
                )
            }
            if (running) CircularProgressIndicator(Modifier.size(22.dp), color = c.gold, strokeWidth = 2.dp)
            Spacer(Modifier.width(8.dp))
            Switch(
                checked = j.enabled,
                onCheckedChange = { on -> val n = j.copy(enabled = on); BackupStore.save(n); Backups.schedule(ctx, n) },
                colors = SwitchDefaults.colors(checkedTrackColor = Navy, checkedThumbColor = c.gold),
            )
        }
        if (expanded) {
            HorizontalDivider(Modifier.padding(horizontal = 14.dp), color = c.line)
            Column(Modifier.padding(start = 82.dp, end = 14.dp, bottom = 12.dp)) {
                DetailRow(stringResource(R.string.bk_schedule), scheduleText(j))
                DetailRow(stringResource(R.string.bk_mode), stringResource(if (j.mode == BackupMode.MIRROR) R.string.bk_mode_mirror else R.string.bk_mode_copy))
                if (!j.isRemote) {
                    DetailRow(stringResource(R.string.bk_versions), if (j.keepDays > 0) stringResource(R.string.bk_days, j.keepDays) else stringResource(R.string.bk_off))
                }
                Spacer(Modifier.height(10.dp))
                Conditions(j) { n -> BackupStore.save(n); Backups.schedule(ctx, n) }
                Row(Modifier.padding(top = 6.dp)) {
                    TextButton(onClick = onEdit, modifier = Modifier.testTag("bk_edit")) { Text(stringResource(R.string.action_edit), color = c.gold) }
                    TextButton(onClick = { Backups.cancel(ctx, j.id); BackupStore.delete(j.id) }, modifier = Modifier.testTag("bk_delete")) {
                        Text(stringResource(R.string.action_delete), color = c.text)
                    }
                }
            }
        }
        if (!expanded) HorizontalDivider(Modifier.padding(horizontal = 14.dp), color = c.line)
    }
}

@Composable
private fun DetailRow(label: String, value: String) {
    val c = M.colors
    Row(Modifier.fillMaxWidth().padding(vertical = 12.dp), verticalAlignment = Alignment.CenterVertically) {
        Text(label, fontFamily = Inter, fontSize = 16.sp, color = c.text, modifier = Modifier.weight(1f))
        Text(value, fontFamily = Inter, fontSize = 15.sp, color = c.textMuted)
    }
    HorizontalDivider(color = c.line)
}

@Composable
private fun Chip(text: String, selected: Boolean, tag: String? = null, onClick: () -> Unit) {
    val c = M.colors
    Box(
        Modifier.clip(RoundedCornerShape(4.dp)).background(if (selected) c.surface else c.background)
            .border(1.dp, c.line, RoundedCornerShape(4.dp))
            .drawBehind { if (selected) drawRect(c.gold, size = size.copy(height = 3.dp.toPx())) }
            .clickable(onClick = onClick).padding(horizontal = 12.dp, vertical = 9.dp)
            .then(if (tag != null) Modifier.testTag(tag) else Modifier),
    ) { Text(text.uppercase(), style = LabelCaps, color = if (selected) c.text else c.textMuted, maxLines = 1) }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun Conditions(j: BackupJob, onChange: (BackupJob) -> Unit) {
    FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
        if (j.isRemote) Chip(stringResource(R.string.bk_wifi_only), j.wifiOnly) { onChange(j.copy(wifiOnly = !j.wifiOnly)) }
        Chip(stringResource(R.string.bk_charging_only), j.chargingOnly) { onChange(j.copy(chargingOnly = !j.chargingOnly)) }
        Chip(stringResource(R.string.bk_battery), j.batteryMin) { onChange(j.copy(batteryMin = !j.batteryMin)) }
    }
}

/** Skapa eller ändra ett jobb. */
@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun JobEditor(existing: BackupJob?, onDismiss: () -> Unit, onSave: (BackupJob, Boolean) -> Unit) {
    val c = M.colors
    val conns by ConnStore.conns.collectAsStateWithLifecycle()
    val r = root()
    var name by remember { mutableStateOf(existing?.name ?: "") }
    var source by remember { mutableStateOf(existing?.source ?: File(r, "DCIM").path) }
    var remote by remember { mutableStateOf(existing?.isRemote ?: false) }
    var connId by remember { mutableStateOf(existing?.connId?.ifEmpty { null } ?: conns.firstOrNull()?.id ?: "") }
    var localTarget by remember { mutableStateOf(if (existing != null && !existing.isRemote) existing.targetPath else File(r, "Backup").path) }
    var remoteTarget by remember { mutableStateOf(if (existing?.isRemote == true) existing.targetPath else "Milaffat/Backup") }
    var repeat by remember { mutableStateOf(existing?.repeat ?: Repeat.DAILY) }
    var hour by remember { mutableIntStateOf(existing?.hour ?: 2) }
    var day by remember { mutableIntStateOf(existing?.day ?: Calendar.SUNDAY) }
    var mode by remember { mutableStateOf(existing?.mode ?: BackupMode.COPY_NEW) }
    var keep by remember { mutableIntStateOf(existing?.keepDays ?: 30) }

    val srcFile = File(source.trim())
    val tgt = if (remote) remoteTarget.trim().trim('/') else localTarget.trim()
    val inside = !remote && (File(tgt).canonicalPath + "/").startsWith(srcFile.canonicalPath + "/")
    val err = when {
        !srcFile.isDirectory -> stringResource(R.string.bk_err_source)
        remote && conns.none { it.id == connId } -> stringResource(R.string.bk_err_conn)
        !remote && tgt.isEmpty() -> stringResource(R.string.bk_err_target)
        inside -> stringResource(R.string.bk_err_inside)
        else -> null
    }

    Dialog(onDismissRequest = onDismiss, properties = DialogProperties(usePlatformDefaultWidth = false)) {
        Column(Modifier.fillMaxSize().background(c.background).systemBarsPadding().imePadding()) {
            Row(Modifier.fillMaxWidth().padding(horizontal = 12.dp, vertical = 8.dp), verticalAlignment = Alignment.CenterVertically) {
                Text(
                    stringResource(if (existing == null) R.string.bk_add else R.string.bk_edit_title),
                    fontFamily = Serif, fontSize = 26.sp, color = c.text, modifier = Modifier.weight(1f).padding(start = 8.dp),
                )
                CircleButton(Icons.Outlined.Close, stringResource(R.string.action_cancel), onClick = onDismiss)
            }
            Column(Modifier.weight(1f).verticalScroll(rememberScrollState()).padding(horizontal = 20.dp)) {
                SectionLabel(stringResource(R.string.bk_from))
                Row(Modifier.horizontalScroll(rememberScrollState()).padding(vertical = 8.dp), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    listOf("DCIM" to R.string.bk_src_camera, "Pictures" to R.string.bk_src_pictures, "Documents" to R.string.bk_src_documents,
                        "Download" to R.string.bk_src_download, "Music" to R.string.bk_src_music).forEach { (dir, res) ->
                        val p = File(r, dir).path
                        Chip(stringResource(res), source == p, "bk_src_$dir") { source = p }
                    }
                }
                OutlinedTextField(source, { source = it }, singleLine = true, modifier = Modifier.fillMaxWidth().testTag("bk_source"))
                Spacer(Modifier.height(16.dp))
                SectionLabel(stringResource(R.string.bk_to))
                Row(Modifier.padding(vertical = 8.dp), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    Chip(stringResource(R.string.bk_to_folder), !remote, "bk_to_folder") { remote = false }
                    Chip(stringResource(R.string.bk_to_network), remote, "bk_to_network") { remote = true }
                }
                if (!remote) {
                    OutlinedTextField(localTarget, { localTarget = it }, singleLine = true, modifier = Modifier.fillMaxWidth().testTag("bk_target"))
                } else {
                    if (conns.isEmpty()) Text(stringResource(R.string.bk_err_conn), color = c.textMuted, fontSize = 14.sp)
                    FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                        conns.forEach { cn -> Chip(cn.name, connId == cn.id, "bk_conn_${cn.name}") { connId = cn.id } }
                    }
                    Spacer(Modifier.height(8.dp))
                    OutlinedTextField(
                        remoteTarget, { remoteTarget = it }, singleLine = true, label = { Text(stringResource(R.string.bk_remote_folder)) },
                        modifier = Modifier.fillMaxWidth().testTag("bk_remote_target"),
                    )
                }
                Spacer(Modifier.height(16.dp))
                SectionLabel(stringResource(R.string.bk_schedule))
                Row(Modifier.padding(vertical = 8.dp), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    Chip(stringResource(R.string.bk_rep_manual), repeat == Repeat.MANUAL, "bk_rep_manual") { repeat = Repeat.MANUAL }
                    Chip(stringResource(R.string.bk_rep_daily), repeat == Repeat.DAILY, "bk_rep_daily") { repeat = Repeat.DAILY }
                    Chip(stringResource(R.string.bk_rep_weekly), repeat == Repeat.WEEKLY, "bk_rep_weekly") { repeat = Repeat.WEEKLY }
                }
                if (repeat == Repeat.WEEKLY) {
                    Row(Modifier.horizontalScroll(rememberScrollState()).padding(bottom = 8.dp), horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                        listOf(Calendar.MONDAY, Calendar.TUESDAY, Calendar.WEDNESDAY, Calendar.THURSDAY, Calendar.FRIDAY, Calendar.SATURDAY, Calendar.SUNDAY).forEach { d ->
                            Chip(dayName(d).take(3), day == d) { day = d }
                        }
                    }
                }
                if (repeat != Repeat.MANUAL) {
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        Text(stringResource(R.string.bk_time), fontFamily = Inter, color = c.textMuted)
                        Slider(
                            value = hour.toFloat(), onValueChange = { hour = it.toInt() }, valueRange = 0f..23f, steps = 22,
                            colors = SliderDefaults.colors(thumbColor = Navy, activeTrackColor = c.gold, inactiveTrackColor = c.line),
                            modifier = Modifier.weight(1f).padding(horizontal = 10.dp),
                        )
                        Text(hm(hour), fontFamily = Inter, fontWeight = FontWeight.SemiBold, color = c.text)
                    }
                }
                Spacer(Modifier.height(12.dp))
                SectionLabel(stringResource(R.string.bk_mode))
                Column(Modifier.padding(vertical = 8.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    Chip(stringResource(R.string.bk_mode_copy), mode == BackupMode.COPY_NEW, "bk_mode_copy") { mode = BackupMode.COPY_NEW }
                    Chip(stringResource(R.string.bk_mode_mirror), mode == BackupMode.MIRROR, "bk_mode_mirror") { mode = BackupMode.MIRROR }
                }
                if (!remote) {
                    Spacer(Modifier.height(8.dp))
                    SectionLabel(stringResource(R.string.bk_versions))
                    Row(Modifier.padding(vertical = 8.dp), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        listOf(0, 7, 30, 90).forEach { d ->
                            Chip(if (d == 0) stringResource(R.string.bk_off) else stringResource(R.string.bk_days, d), keep == d) { keep = d }
                        }
                    }
                    Text(stringResource(R.string.bk_versions_info), fontFamily = Inter, fontSize = 13.sp, color = c.textMuted)
                }
                Spacer(Modifier.height(12.dp))
                SectionLabel(stringResource(R.string.bk_name))
                OutlinedTextField(
                    name, { name = it }, singleLine = true,
                    placeholder = { Text(defaultName(srcFile, remote, conns.firstOrNull { it.id == connId }?.name, tgt)) },
                    modifier = Modifier.fillMaxWidth().padding(vertical = 8.dp).testTag("bk_name"),
                )
                if (err != null) Text(err, color = MaterialTheme.colorScheme.error, fontSize = 14.sp, modifier = Modifier.testTag("bk_error"))
                Spacer(Modifier.height(16.dp))
            }
            Row(Modifier.fillMaxWidth().padding(16.dp), horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                OutlinedButton(onClick = onDismiss, modifier = Modifier.weight(1f).height(52.dp), shape = RoundedCornerShape(50)) {
                    Text(stringResource(R.string.action_cancel).uppercase(), style = LabelCaps, color = c.text)
                }
                Button(
                    onClick = {
                        val cn = if (remote) connId else ""
                        val base = existing ?: BackupJob(name = "", source = "", targetPath = "")
                        val job = base.copy(
                            name = name.trim().ifEmpty { defaultName(srcFile, remote, conns.firstOrNull { it.id == connId }?.name, tgt) },
                            source = srcFile.path, connId = cn, targetPath = tgt, repeat = repeat, hour = hour, day = day,
                            mode = mode, keepDays = if (remote) 0 else keep,
                        )
                        val changed = existing != null && (existing.source != job.source || existing.connId != job.connId || existing.targetPath != job.targetPath)
                        onSave(job, changed)
                    },
                    enabled = err == null,
                    modifier = Modifier.weight(1f).height(52.dp).testTag("bk_save"), shape = RoundedCornerShape(50),
                    colors = ButtonDefaults.buttonColors(containerColor = Navy),
                ) { Text(stringResource(R.string.action_save).uppercase(), style = LabelCaps, color = Color.White) }
            }
        }
    }
}

private fun defaultName(src: File, remote: Boolean, connName: String?, tgt: String): String {
    val to = if (remote) connName ?: "" else File(tgt).name
    return "${src.name} → $to"
}
