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
import app.milaffat.ui.components.onMain
import app.milaffat.backup.BackupJob
import app.milaffat.backup.BackupMode
import app.milaffat.backup.BackupStore
import app.milaffat.backup.Backups
import app.milaffat.backup.Repeat
import app.milaffat.backup.Schedule
import app.milaffat.backup.BackupAlerts
import app.milaffat.backup.DiskMatch
import app.milaffat.backup.DiskMatcher
import app.milaffat.backup.Disks
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.withContext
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

internal fun dayName(day: Int): String {
    val c = Calendar.getInstance().apply { set(Calendar.DAY_OF_WEEK, day) }
    return SimpleDateFormat("EEEE", Locale.getDefault()).format(c.time)
}

@Composable
private fun scheduleText(j: BackupJob): String = when (j.repeat) {
    Repeat.MANUAL -> stringResource(R.string.bk_manual)
    Repeat.DAILY -> stringResource(R.string.bk_daily_at, timeText(j.hour, j.minute))
    Repeat.WEEKLY -> stringResource(R.string.bk_weekly_at, dayName(j.day), timeText(j.hour, j.minute))
}

@Composable
private fun targetText(j: BackupJob): String {
    if (j.onDisk) return j.disk.label + " › " + j.diskRel.replace("/", " › ")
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
    var restoring by remember { mutableStateOf<BackupJob?>(null) }
    // Vilka diskar som sitter i: läses om varannan sekund så att varningar och "Kör nu" stämmer
    var diskState by remember { mutableStateOf<Map<String, DiskMatch>>(emptyMap()) }
    LaunchedEffect(jobs) { onMain {
        while (true) {
            diskState = withContext(Dispatchers.IO) {
                val disks = Disks.list(ctx)
                jobs.filter { it.onDisk }.associate { it.id to DiskMatcher.match(it.disk, disks, Disks::readMarker) }
            }
            delay(2000)
        }
    } }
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
                JobCard(
                    j, expanded == j.id, j.id in running, diskState[j.id],
                    onToggleExpand = { expanded = if (expanded == j.id) null else j.id }, onEdit = { editing = j }, onRestore = { restoring = j },
                )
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
        JobEditor(editing, onDismiss = { adding = false; editing = null }) { list, changedTarget ->
            list.forEach { job ->
                if (changedTarget) BackupStore.resetState(job.id)
                BackupStore.save(job)
                Backups.schedule(ctx, job)
            }
            expanded = list.firstOrNull()?.id
            adding = false; editing = null
        }
    }
    restoring?.let { j -> RestoreDialog(j) { restoring = null } }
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
private fun RunRow(r: app.milaffat.backup.BackupRun, showName: Boolean = true) {
    val c = M.colors
    val ctx = LocalContext.current
    Column {
        Row(Modifier.fillMaxWidth().padding(horizontal = 6.dp, vertical = 12.dp).testTag("bk_run_row"), verticalAlignment = Alignment.CenterVertically) {
            Box(Modifier.size(9.dp).clip(CircleShape).background(if (r.error == null) c.gold else Red))
            Spacer(Modifier.width(12.dp))
            Text(
                (if (showName) r.name + " · " else "") + (r.error ?: stringResource(R.string.bk_files, r.copied, Format.size(ctx, r.bytes))),
                fontFamily = Inter, fontSize = 15.sp, color = c.text, maxLines = 1, overflow = TextOverflow.Ellipsis, modifier = Modifier.weight(1f),
            )
            Text(whenText(r.time), fontFamily = Inter, fontSize = 14.sp, color = c.textMuted)
        }
        HorizontalDivider(color = c.line)
    }
}

@Composable
private fun JobCard(
    j: BackupJob, expanded: Boolean, running: Boolean, disk: DiskMatch?,
    onToggleExpand: () -> Unit, onEdit: () -> Unit, onRestore: () -> Unit,
) {
    val c = M.colors
    val ctx = LocalContext.current
    val status = when {
        running -> stringResource(R.string.bk_running_now)
        !j.enabled -> stringResource(R.string.bk_paused)
        j.lastError != null && j.lastRun > 0 -> j.lastError
        j.lastRun > 0 -> stringResource(R.string.bk_done_at, whenText(j.lastRun), j.lastCopied, Format.size(ctx, j.lastBytes))
        else -> stringResource(R.string.bk_never)
    }
    val next = if (j.enabled) Schedule.next(j, System.currentTimeMillis()) else null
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
                val lastOk = BackupStore.lastOk(j.id)
                val extra = listOfNotNull(
                    if (j.lastError != null && lastOk > 0) stringResource(R.string.bk_last_ok, whenText(lastOk)) else null,
                    next?.let { stringResource(R.string.bk_next, whenText(it)) },
                ).joinToString(" · ")
                if (extra.isNotEmpty()) Text(extra, fontFamily = Inter, fontSize = 13.sp, color = c.textMuted, modifier = Modifier.testTag("bk_next_${j.name}"))
            }
            if (running) CircularProgressIndicator(Modifier.size(22.dp), color = c.gold, strokeWidth = 2.dp)
            Spacer(Modifier.width(8.dp))
            Switch(
                checked = j.enabled,
                onCheckedChange = { on -> val n = j.copy(enabled = on); BackupStore.save(n); Backups.schedule(ctx, n) },
                colors = SwitchDefaults.colors(checkedTrackColor = Navy, checkedThumbColor = c.gold),
            )
        }
        DiskBanner(j, disk, running)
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
                JobHistory(j)
                Row(Modifier.padding(top = 6.dp)) {
                    TextButton(onClick = onEdit, modifier = Modifier.testTag("bk_edit")) { Text(stringResource(R.string.action_edit), color = c.gold) }
                    TextButton(onClick = onRestore, modifier = Modifier.testTag("bk_restore")) { Text(stringResource(R.string.bk_restore), color = c.gold) }
                    TextButton(onClick = { Backups.cancel(ctx, j.id); BackupStore.delete(j.id) }, modifier = Modifier.testTag("bk_delete")) {
                        Text(stringResource(R.string.action_delete), color = c.text)
                    }
                }
            }
        }
        if (!expanded) HorizontalDivider(Modifier.padding(horizontal = 14.dp), color = c.line)
    }
}

/** Varning när disken saknas eller är fel disk, och "Kör nu" när den är tillbaka efter en missad körning. */
@Composable
private fun DiskBanner(j: BackupJob, disk: DiskMatch?, running: Boolean) {
    if (!j.onDisk || disk == null || running) return
    val c = M.colors
    val ctx = LocalContext.current
    val warn = Color(0xFFE0A040)
    Column(Modifier.fillMaxWidth().padding(start = 82.dp, end = 14.dp, bottom = 10.dp)) {
        when (disk) {
            DiskMatch.Missing -> Text(
                stringResource(R.string.bk_disk_waiting, j.disk.label), color = warn, fontFamily = Inter, fontSize = 14.sp,
                modifier = Modifier.testTag("bk_disk_missing_${j.name}"),
            )
            is DiskMatch.Other -> {
                Text(
                    stringResource(R.string.bk_disk_other, disk.disk.label, j.disk.label), color = warn, fontFamily = Inter, fontSize = 14.sp,
                    modifier = Modifier.testTag("bk_disk_other_${j.name}"),
                )
                TextButton(
                    onClick = {
                        // Byt till det här kortet: jobbet hör nu till det, och allt kopieras på nytt dit
                        val n = j.copy(disk = Disks.refFor(disk.disk), targetPath = File(disk.disk.path, j.diskRel).path, missed = false)
                        BackupStore.resetState(j.id)
                        BackupStore.save(n)
                        Backups.schedule(ctx, n)
                    },
                    modifier = Modifier.testTag("bk_use_disk_${j.name}"),
                ) { Text(stringResource(R.string.bk_use_this_disk), color = c.textMuted) }
            }
            is DiskMatch.Found -> if (j.missed) {
                Text(
                    stringResource(R.string.bk_disk_present, j.disk.label), color = c.gold, fontFamily = Inter, fontSize = 14.sp,
                    modifier = Modifier.testTag("bk_disk_back_${j.name}"),
                )
                TextButton(
                    onClick = { BackupAlerts.cancel(ctx, j); Backups.runManual(ctx, j) },
                    modifier = Modifier.testTag("bk_run_missed_${j.name}"),
                ) { Text(stringResource(R.string.bk_run_now), color = c.gold) }
            }
        }
    }
}

/** Tidigare körningar för jobbet. */
@Composable
private fun JobHistory(j: BackupJob) {
    val runs = BackupStore.runs.collectAsStateWithLifecycle().value.filter { it.jobId == j.id }.take(10)
    if (runs.isEmpty()) return
    val c = M.colors
    Spacer(Modifier.height(8.dp))
    Text(stringResource(R.string.bk_history).uppercase(), style = LabelCaps, color = c.gold)
    Column(Modifier.testTag("bk_hist_${j.name}")) { runs.forEach { RunRow(it, showName = false) } }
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
internal fun Chip(text: String, selected: Boolean, tag: String? = null, onClick: () -> Unit) {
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

