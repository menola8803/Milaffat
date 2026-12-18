package app.milaffat.ui.backup

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.Close
import androidx.compose.material.icons.outlined.Keyboard
import androidx.compose.material.icons.outlined.Schedule
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import app.milaffat.R
import app.milaffat.ui.components.onMain
import app.milaffat.backup.BackupJob
import app.milaffat.backup.BackupMode
import app.milaffat.backup.Disk
import app.milaffat.backup.DiskRef
import app.milaffat.backup.Disks
import app.milaffat.backup.Repeat
import app.milaffat.data.Settings
import app.milaffat.net.ConnStore
import app.milaffat.net.Proto
import app.milaffat.net.RemoteConn
import app.milaffat.net.RemoteFs
import app.milaffat.net.RemotePath
import app.milaffat.ui.components.CircleButton
import app.milaffat.ui.components.DialogConfirm
import app.milaffat.ui.components.DialogDismiss
import app.milaffat.ui.components.FolderPickerDialog
import app.milaffat.ui.components.FolderSource
import app.milaffat.ui.components.LocalFolders
import app.milaffat.ui.components.SectionLabel
import app.milaffat.ui.files.Format
import app.milaffat.ui.theme.Inter
import app.milaffat.ui.theme.LabelCaps
import app.milaffat.ui.theme.M
import app.milaffat.ui.theme.Serif
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import java.io.File
import java.util.Calendar

/** Mappar på en server eller i Google Drive. */
class RemoteFolders(private val conn: RemoteConn) : FolderSource {
    override val root = ""
    override fun folders(path: String) = RemoteFs.connect(conn).use { fs ->
        fs.list(path).filter { it.isDir && !it.name.startsWith(".") }.map { it.name }.sortedBy { it.lowercase() }
    }
    override fun mkdir(path: String, name: String) = RemoteFs.connect(conn).use { it.mkdir(RemotePath.join(path, name)) }
    override fun child(path: String, name: String) = RemotePath.join(path, name)
    override fun parent(path: String) = RemotePath.parent(path)
    override fun label(path: String) = (listOf(conn.name) + path.split('/').filter { it.isNotEmpty() }).joinToString(" › ")
}

/** Ett mål i listan "Till": telefonen, en disk eller ett nätverk/moln. Varje mål har sin egen tid. */
class TargetChoice(
    val key: String,
    val label: String,
    val sub: String,
    val disk: Disk? = null,
    val conn: RemoteConn? = null,
    path: String,
    checked: Boolean = false,
    repeat: Repeat = Repeat.DAILY,
    hour: Int = 2,
    minute: Int = 0,
    day: Int = Calendar.SUNDAY,
) {
    var path by mutableStateOf(path)
    var checked by mutableStateOf(checked)
    var repeat by mutableStateOf(repeat)
    var hour by mutableIntStateOf(hour)
    var minute by mutableIntStateOf(minute)
    var day by mutableIntStateOf(day)
    val isRemote get() = conn != null
}

object BackupTargets {
    /** Alla mål som är inställda just nu: telefonen, inkopplade diskar och sparade nätverk/moln. */
    fun available(disks: List<Disk>, conns: List<RemoteConn>, driveOn: Boolean, phoneLabel: String, free: (Long) -> String): List<TargetChoice> {
        val out = ArrayList<TargetChoice>()
        disks.firstOrNull { !it.removable }?.let { d ->
            out += TargetChoice("phone", phoneLabel, free(d.free), path = File(d.path, "Backup").path)
        }
        disks.filter { it.removable }.forEach { d ->
            out += TargetChoice("disk:${d.uuid ?: d.path}", d.label, free(d.free), disk = d, path = File(d.path, "Backup").path)
        }
        conns.filter { driveOn || it.proto != Proto.GDRIVE }.forEach { c ->
            out += TargetChoice("conn:${c.id}", c.name, c.proto.label, conn = c, path = "Milaffat/Backup")
        }
        return out
    }

    /** Ett namn som "DCIM → SanDisk/Backup". */
    fun defaultName(src: File, t: TargetChoice): String = "${src.name} → ${t.label}/" + when {
        t.isRemote -> t.path.trim('/').substringAfterLast('/')
        else -> File(t.path).name
    }

    /** Sökvägen på disken räknat från diskens rot ("" = roten). */
    fun relOnDisk(diskPath: String, path: String): String {
        val p = path.trim().trimEnd('/')
        val d = diskPath.trimEnd('/')
        return if (p == d) "" else p.removePrefix("$d/")
    }

    /** Skapar ett jobb per valt mål. [base] är jobbet som ändras (bara ett mål då). */
    fun jobs(
        base: BackupJob?, source: File, choices: List<TargetChoice>, mode: BackupMode, keep: Int, name: String,
        diskRef: (Disk) -> DiskRef,
    ): List<BackupJob> {
        val picked = choices.filter { it.checked }
        return picked.map { t ->
            val start = base ?: BackupJob(name = "", source = "", targetPath = "")
            val disk = t.disk
            start.copy(
                name = if (picked.size == 1 && name.isNotBlank()) name.trim() else defaultName(source, t),
                source = source.path,
                connId = t.conn?.id ?: "",
                targetPath = if (t.isRemote) t.path.trim().trim('/') else t.path.trim(),
                repeat = t.repeat, hour = t.hour, minute = t.minute, day = t.day,
                mode = mode, keepDays = if (t.isRemote) 0 else keep,
                disk = if (disk != null) diskRef(disk) else DiskRef("", 0, "", ""),
                diskRel = if (disk != null) relOnDisk(disk.path, t.path) else "",
                missed = false,
            )
        }
    }
}

internal fun timeText(h: Int, m: Int) = "%02d:%02d".format(h, m)

@Composable
internal fun scheduleShort(repeat: Repeat, hour: Int, minute: Int, day: Int): String = when (repeat) {
    Repeat.MANUAL -> stringResource(R.string.bk_rep_manual)
    Repeat.DAILY -> stringResource(R.string.bk_daily_at, timeText(hour, minute))
    Repeat.WEEKLY -> stringResource(R.string.bk_weekly_at, dayName(day), timeText(hour, minute))
}

/** Skapa eller ändra ett jobb. Nya jobb kan gå till flera mål, vart och ett med egen tid. */
@Composable
internal fun JobEditor(existing: BackupJob?, onDismiss: () -> Unit, onSave: (List<BackupJob>, Boolean) -> Unit) {
    val c = M.colors
    val ctx = LocalContext.current
    val conns by ConnStore.conns.collectAsStateWithLifecycle()
    val driveOn = Settings.state.collectAsStateWithLifecycle().value.googleDrive
    var disks by remember { mutableStateOf<List<Disk>?>(null) }
    LaunchedEffect(Unit) { onMain { disks = withContext(Dispatchers.IO) { Disks.list(ctx) } } }
    val primary = disks?.firstOrNull { !it.removable }?.path ?: android.os.Environment.getExternalStorageDirectory().path
    val phoneLabel = stringResource(R.string.bk_phone)

    var source by remember { mutableStateOf(existing?.source ?: File(primary, "DCIM").path) }
    var name by remember { mutableStateOf(existing?.name ?: "") }
    var mode by remember { mutableStateOf(existing?.mode ?: BackupMode.COPY_NEW) }
    var keep by remember { mutableIntStateOf(existing?.keepDays ?: 30) }
    val choices = remember { mutableStateListOf<TargetChoice>() }
    // Fyll listan med mål när diskarna är lästa (och när nätverk läggs till). Val som redan gjorts behålls.
    LaunchedEffect(disks, conns, driveOn) {
        val d = disks ?: return@LaunchedEffect
        val fresh = BackupTargets.available(d, conns, driveOn, phoneLabel) { ctx.getString(R.string.bk_free, Format.size(ctx, it)) }
        val old = choices.associateBy { it.key }
        val list = if (existing == null) {
            fresh.map { f -> old[f.key] ?: f }.also { l -> if (old.isEmpty()) l.firstOrNull()?.checked = true }
        } else {
            listOf(old.values.firstOrNull() ?: existingChoice(existing, fresh, phoneLabel))
        }
        choices.clear(); choices.addAll(list)
    }
    var picking by remember { mutableStateOf<TargetChoice?>(null) }
    var pickingSource by remember { mutableStateOf(false) }
    var timing by remember { mutableStateOf<TargetChoice?>(null) }

    val srcFile = File(source.trim())
    val picked = choices.filter { it.checked }
    val err = when {
        !srcFile.isDirectory -> stringResource(R.string.bk_err_source)
        picked.isEmpty() -> stringResource(R.string.bk_no_target)
        picked.any { it.path.isBlank() && !it.isRemote } -> stringResource(R.string.bk_err_target)
        picked.any { !it.isRemote && (File(it.path.trim()).absolutePath + "/").startsWith(srcFile.absolutePath + "/") } -> stringResource(R.string.bk_err_inside)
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
            Column(Modifier.weight(1f).verticalScroll(rememberScrollState()).padding(horizontal = 20.dp).testTag("bk_editor")) {
                SectionLabel(stringResource(R.string.bk_from))
                Row(Modifier.horizontalScroll(rememberScrollState()).padding(vertical = 8.dp), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    listOf("DCIM" to R.string.bk_src_camera, "Pictures" to R.string.bk_src_pictures, "Documents" to R.string.bk_src_documents,
                        "Download" to R.string.bk_src_download, "Music" to R.string.bk_src_music).forEach { (dir, res) ->
                        val p = File(primary, dir).path
                        Chip(stringResource(res), source == p, "bk_src_$dir") { source = p }
                    }
                    PickChip("bk_src_pick") { pickingSource = true }
                }
                OutlinedTextField(source, { source = it }, singleLine = true, modifier = Modifier.fillMaxWidth().testTag("bk_source"))
                Spacer(Modifier.height(16.dp))
                SectionLabel(stringResource(if (existing == null) R.string.bk_to_many else R.string.bk_to))
                Spacer(Modifier.height(6.dp))
                if (disks == null) CircularProgressIndicator(color = c.gold, modifier = Modifier.size(24.dp))
                choices.forEach { t -> TargetRow(t, existing == null, onPick = { picking = t }, onTime = { timing = t }) }
                if (existing == null && conns.none { driveOn || it.proto != Proto.GDRIVE }) {
                    Text(stringResource(R.string.bk_add_network_hint), fontFamily = Inter, fontSize = 13.sp, color = c.textMuted, modifier = Modifier.padding(vertical = 6.dp))
                }
                Spacer(Modifier.height(12.dp))
                SectionLabel(stringResource(R.string.bk_mode))
                Column(Modifier.padding(vertical = 8.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    Chip(stringResource(R.string.bk_mode_copy), mode == BackupMode.COPY_NEW, "bk_mode_copy") { mode = BackupMode.COPY_NEW }
                    Chip(stringResource(R.string.bk_mode_mirror), mode == BackupMode.MIRROR, "bk_mode_mirror") { mode = BackupMode.MIRROR }
                }
                if (picked.any { !it.isRemote }) {
                    Spacer(Modifier.height(8.dp))
                    SectionLabel(stringResource(R.string.bk_versions))
                    Row(Modifier.padding(vertical = 8.dp), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        listOf(0, 7, 30, 90).forEach { d ->
                            Chip(if (d == 0) stringResource(R.string.bk_off) else stringResource(R.string.bk_days, d), keep == d, "bk_keep_$d") { keep = d }
                        }
                    }
                    Text(stringResource(R.string.bk_versions_info), fontFamily = Inter, fontSize = 13.sp, color = c.textMuted)
                }
                if (picked.size <= 1) {
                    Spacer(Modifier.height(12.dp))
                    SectionLabel(stringResource(R.string.bk_name))
                    OutlinedTextField(
                        name, { name = it }, singleLine = true,
                        placeholder = { Text(picked.firstOrNull()?.let { BackupTargets.defaultName(srcFile, it) } ?: "") },
                        modifier = Modifier.fillMaxWidth().padding(vertical = 8.dp).testTag("bk_name"),
                    )
                } else {
                    Spacer(Modifier.height(10.dp))
                    Text(stringResource(R.string.bk_many_jobs, picked.size), fontFamily = Inter, fontSize = 13.sp, color = c.textMuted, modifier = Modifier.testTag("bk_many"))
                }
                if (err != null) Text(err, color = MaterialTheme.colorScheme.error, fontSize = 14.sp, modifier = Modifier.testTag("bk_error"))
                Spacer(Modifier.height(16.dp))
            }
            Row(Modifier.fillMaxWidth().padding(16.dp), horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                OutlinedButton(onClick = onDismiss, modifier = Modifier.weight(1f).height(52.dp), shape = RoundedCornerShape(50)) {
                    Text(stringResource(R.string.action_cancel).uppercase(), style = LabelCaps, color = c.text)
                }
                Button(
                    onClick = {
                        val jobs = BackupTargets.jobs(existing, srcFile, choices, mode, keep, name) { d ->
                            // Behåll samma disk vid ändring, annars läs eller skapa diskens märkfil
                            if (existing != null && existing.onDisk && existing.disk.uuid == (d.uuid ?: "")) existing.disk else Disks.refFor(d)
                        }
                        val j = jobs.firstOrNull()
                        val changed = existing != null && j != null &&
                            (existing.source != j.source || existing.connId != j.connId || existing.targetPath != j.targetPath)
                        onSave(jobs, changed)
                    },
                    enabled = err == null,
                    modifier = Modifier.weight(1f).height(52.dp).testTag("bk_save"), shape = RoundedCornerShape(50),
                    colors = ButtonDefaults.buttonColors(containerColor = Color(0xFF14233A)),
                ) { Text(stringResource(R.string.action_save).uppercase(), style = LabelCaps, color = Color.White) }
            }
        }
        if (pickingSource) {
            val src = remember(primary) { LocalFolders(primary, phoneLabel) }
            FolderPickerDialog(
                src, srcFile.takeIf { it.isDirectory }?.path ?: primary,
                stringResource(R.string.pick_this_folder), onDismiss = { pickingSource = false },
            ) { source = it; pickingSource = false }
        }
        picking?.let { t ->
            val src: FolderSource = remember(t.key) {
                val conn = t.conn
                val disk = t.disk
                when {
                    conn != null -> RemoteFolders(conn)
                    disk != null -> LocalFolders(disk.path, t.label)
                    else -> LocalFolders(primary, phoneLabel)
                }
            }
            val start = if (t.isRemote) "" else t.path.takeIf { File(it).isDirectory } ?: src.root
            FolderPickerDialog(src, start, stringResource(R.string.pick_this_folder), onDismiss = { picking = null }) { p -> t.path = p; picking = null }
        }
        timing?.let { t ->
            ScheduleDialog(t.repeat, t.hour, t.minute, t.day, onDismiss = { timing = null }) { r, h, m, d ->
                t.repeat = r; t.hour = h; t.minute = m; t.day = d; timing = null
            }
        }
    }
}

/** Jobbets eget mål när det ändras. */
private fun existingChoice(j: BackupJob, fresh: List<TargetChoice>, phoneLabel: String): TargetChoice {
    val key = when {
        j.isRemote -> "conn:${j.connId}"
        j.onDisk -> fresh.firstOrNull { it.disk != null && it.disk.uuid == j.disk.uuid }?.key ?: "disk:${j.disk.uuid}"
        else -> "phone"
    }
    val f = fresh.firstOrNull { it.key == key }
    val disk = f?.disk
    val path = if (j.onDisk && disk != null) File(disk.path, j.diskRel).path else j.targetPath
    val label = f?.label ?: when {
        j.onDisk -> j.disk.label
        j.isRemote -> ConnStore.get(j.connId)?.name ?: "?"
        else -> phoneLabel
    }
    return TargetChoice(
        key, label, f?.sub ?: "", disk = disk, conn = f?.conn ?: ConnStore.get(j.connId), path = path, checked = true,
        repeat = j.repeat, hour = j.hour, minute = j.minute, day = j.day,
    )
}

@Composable
private fun PickChip(tag: String, onClick: () -> Unit) {
    val c = M.colors
    Box(
        Modifier.clip(RoundedCornerShape(4.dp)).border(1.dp, c.gold, RoundedCornerShape(4.dp))
            .clickable(onClick = onClick).padding(horizontal = 12.dp, vertical = 9.dp).testTag(tag),
    ) { Text(stringResource(R.string.pick_folder_short).uppercase(), style = LabelCaps, color = c.gold, maxLines = 1) }
}

@Composable
private fun TargetRow(t: TargetChoice, checkable: Boolean, onPick: () -> Unit, onTime: () -> Unit) {
    val c = M.colors
    val shape = RoundedCornerShape(8.dp)
    Column(
        Modifier.fillMaxWidth().padding(vertical = 4.dp).clip(shape)
            .background(if (t.checked) c.surface else c.background)
            .border(1.dp, c.line, shape)
            .drawBehind { if (t.checked) drawRect(c.gold, size = size.copy(width = 3.dp.toPx())) }
            .testTag("bk_target_${t.key}"),
    ) {
        Row(
            Modifier.fillMaxWidth().then(if (checkable) Modifier.clickable { t.checked = !t.checked } else Modifier).padding(10.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            if (checkable) Checkbox(t.checked, { t.checked = it }, modifier = Modifier.testTag("bk_check_${t.key}"))
            Column(Modifier.weight(1f).padding(start = 4.dp)) {
                Text(t.label, fontFamily = Inter, fontWeight = FontWeight.SemiBold, fontSize = 16.sp, color = c.text)
                if (t.sub.isNotEmpty()) Text(t.sub, fontFamily = Inter, fontSize = 13.sp, color = c.textMuted)
            }
            if (t.checked) {
                Column(
                    Modifier.clip(RoundedCornerShape(6.dp)).clickable(onClick = onTime).padding(6.dp).testTag("bk_when_${t.key}"),
                    horizontalAlignment = Alignment.End,
                ) {
                    Text(if (t.repeat == Repeat.MANUAL) "—" else timeText(t.hour, t.minute), fontFamily = Inter, fontWeight = FontWeight.SemiBold, fontSize = 18.sp, color = c.text)
                    Text(scheduleShort(t.repeat, t.hour, t.minute, t.day), fontFamily = Inter, fontSize = 11.sp, color = c.textMuted, maxLines = 1)
                }
            }
        }
        if (t.checked) {
            Row(Modifier.fillMaxWidth().padding(start = 12.dp, end = 10.dp, bottom = 10.dp), verticalAlignment = Alignment.CenterVertically) {
                OutlinedTextField(
                    t.path, { t.path = it }, singleLine = true,
                    label = { Text(stringResource(if (t.isRemote) R.string.bk_remote_folder else R.string.bk_folder)) },
                    modifier = Modifier.weight(1f).testTag("bk_tpath_${t.key}"),
                )
                Spacer(Modifier.width(8.dp))
                PickChip("bk_tpick_${t.key}", onPick)
            }
        }
    }
}

/** Välj när: manuellt, varje natt eller varje vecka, med en riktig klocka. */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
internal fun ScheduleDialog(repeat0: Repeat, hour0: Int, minute0: Int, day0: Int, onDismiss: () -> Unit, onOk: (Repeat, Int, Int, Int) -> Unit) {
    val c = M.colors
    var repeat by remember { mutableStateOf(repeat0) }
    var day by remember { mutableIntStateOf(day0) }
    var keyboard by remember { mutableStateOf(false) }
    val state = rememberTimePickerState(initialHour = hour0, initialMinute = minute0, is24Hour = true)
    Dialog(onDismissRequest = onDismiss, properties = DialogProperties(usePlatformDefaultWidth = false)) {
        Column(
            Modifier.padding(16.dp).clip(RoundedCornerShape(22.dp)).background(c.card).padding(18.dp)
                .verticalScroll(rememberScrollState()).testTag("bk_time_dialog"),
        ) {
            Text(stringResource(R.string.bk_time_title), fontFamily = Serif, fontSize = 22.sp, color = c.text)
            Row(Modifier.horizontalScroll(rememberScrollState()).padding(vertical = 10.dp), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                Chip(stringResource(R.string.bk_rep_manual), repeat == Repeat.MANUAL, "bk_rep_manual") { repeat = Repeat.MANUAL }
                Chip(stringResource(R.string.bk_rep_daily), repeat == Repeat.DAILY, "bk_rep_daily") { repeat = Repeat.DAILY }
                Chip(stringResource(R.string.bk_rep_weekly), repeat == Repeat.WEEKLY, "bk_rep_weekly") { repeat = Repeat.WEEKLY }
            }
            if (repeat == Repeat.WEEKLY) {
                Row(Modifier.horizontalScroll(rememberScrollState()).padding(bottom = 8.dp), horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                    listOf(Calendar.MONDAY, Calendar.TUESDAY, Calendar.WEDNESDAY, Calendar.THURSDAY, Calendar.FRIDAY, Calendar.SATURDAY, Calendar.SUNDAY).forEach { d ->
                        Chip(dayName(d).take(3), day == d, "bk_day_$d") { day = d }
                    }
                }
            }
            if (repeat != Repeat.MANUAL) {
                val colors = TimePickerDefaults.colors(
                    clockDialColor = c.background, selectorColor = c.gold, timeSelectorSelectedContainerColor = c.gold,
                    timeSelectorSelectedContentColor = c.background, timeSelectorUnselectedContainerColor = c.background,
                    timeSelectorUnselectedContentColor = c.text, clockDialSelectedContentColor = c.background, clockDialUnselectedContentColor = c.text,
                )
                Box(Modifier.fillMaxWidth(), contentAlignment = Alignment.Center) {
                    if (keyboard) TimeInput(state, modifier = Modifier.testTag("bk_time_input"), colors = colors)
                    else TimePicker(state, modifier = Modifier.testTag("bk_time_clock"), colors = colors)
                }
            }
            Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
                if (repeat != Repeat.MANUAL) {
                    IconButton(onClick = { keyboard = !keyboard }, modifier = Modifier.testTag("bk_time_kbd")) {
                        Icon(if (keyboard) Icons.Outlined.Schedule else Icons.Outlined.Keyboard, stringResource(R.string.bk_time_keyboard), tint = c.gold)
                    }
                }
                Spacer(Modifier.width(8.dp))
                Box(Modifier.weight(1f)) { DialogDismiss(onClick = onDismiss) { Text(stringResource(R.string.action_cancel).uppercase()) } }
                Spacer(Modifier.width(12.dp))
                Box(Modifier.weight(1f)) {
                    DialogConfirm(onClick = { onOk(repeat, state.hour, state.minute, day) }, modifier = Modifier.testTag("bk_time_ok")) {
                        Text(stringResource(R.string.action_ok).uppercase())
                    }
                }
            }
        }
    }
}
