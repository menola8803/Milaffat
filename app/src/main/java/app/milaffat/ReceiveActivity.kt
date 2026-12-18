package app.milaffat

import android.content.Intent
import android.os.Bundle
import android.os.Environment
import androidx.activity.compose.BackHandler
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.appcompat.app.AppCompatActivity
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.Download
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import app.milaffat.backup.Conflict
import app.milaffat.data.Settings
import app.milaffat.data.ThemeMode
import app.milaffat.fs.Archives
import app.milaffat.fs.Certs
import app.milaffat.fs.Incoming
import app.milaffat.fs.IncomingItem
import app.milaffat.fs.IncomingLogic
import app.milaffat.fs.SaveResult
import app.milaffat.media.AudioPlayer
import app.milaffat.media.MediaFormats
import app.milaffat.ui.backup.Chip
import app.milaffat.ui.components.FileBadge
import app.milaffat.ui.components.FolderPickerDialog
import app.milaffat.ui.components.LocalFolders
import app.milaffat.ui.components.MiddleText
import app.milaffat.ui.components.ScreenTopBar
import app.milaffat.ui.components.SectionLabel
import app.milaffat.ui.components.onMain
import app.milaffat.ui.files.ArchiveBrowse
import app.milaffat.ui.files.ArchiveBrowser
import app.milaffat.ui.files.CertDialog
import app.milaffat.ui.files.Format
import app.milaffat.ui.permission.hasStorageAccess
import app.milaffat.ui.player.VideoPlayerScreen
import app.milaffat.ui.theme.Inter
import app.milaffat.ui.theme.LabelCaps
import app.milaffat.ui.theme.M
import app.milaffat.ui.theme.MilaffatTheme
import app.milaffat.ui.viewer.DocxViewerScreen
import app.milaffat.ui.viewer.ImageViewerScreen
import app.milaffat.ui.viewer.PdfViewerScreen
import app.milaffat.ui.viewer.TextEditorScreen
import app.milaffat.ui.viewer.ViewerKind
import app.milaffat.ui.viewer.Viewers
import app.milaffat.widget.WidgetOpen
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.io.File

/**
 * Tar emot filer från andra appar.
 * Dela → "Spara i Milaffat": spara en eller flera filer (eller text) i en mapp.
 * Öppna med → Milaffat: visa filen i Milaffats visare, med "Spara kopia".
 */
class ReceiveActivity : AppCompatActivity() {
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        enableEdgeToEdge()
        val start = intent
        setContent {
            val settings by Settings.state.collectAsStateWithLifecycle()
            val dark = when (settings.themeMode) {
                ThemeMode.AUTO -> isSystemInDarkTheme()
                ThemeMode.DARK -> true
                ThemeMode.LIGHT -> false
            }
            MilaffatTheme(dark = dark) {
                Box(Modifier.fillMaxSize().background(M.colors.background)) {
                    if (start.action == Intent.ACTION_VIEW) ViewIncoming(start, onClose = ::finish, onShow = ::showInMilaffat)
                    else ShareIncoming(start, onClose = ::finish, onShow = ::showInMilaffat)
                }
            }
        }
    }

    private fun showInMilaffat(dir: String) {
        startActivity(
            Intent(this, MainActivity::class.java).putExtra(WidgetOpen.EXTRA, WidgetOpen.path(dir))
                .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_SINGLE_TOP),
        )
        finish()
    }
}

/** Dela → Spara i Milaffat. */
@Composable
private fun ShareIncoming(intent: Intent, onClose: () -> Unit, onShow: (String) -> Unit) {
    val ctx = LocalContext.current
    val prefix = stringResource(R.string.rc_text_prefix)
    val items = remember { Incoming.shared(ctx, intent, prefix) }
    SavePanel(items, onClose, onShow)
}

/** Spara filerna i en mapp: välj mapp, vad som händer om filen finns, och spara. */
@Composable
internal fun SavePanel(items: List<IncomingItem>, onClose: () -> Unit, onShow: (String) -> Unit) {
    val c = M.colors
    val ctx = LocalContext.current
    val scope = rememberCoroutineScope()
    val primary = remember { Environment.getExternalStorageDirectory().path }
    var dir by remember { mutableStateOf(Incoming.lastDir(ctx) ?: File(primary, Environment.DIRECTORY_DOWNLOADS).path) }
    var conflict by remember { mutableStateOf(Conflict.KEEP_BOTH) }
    var picking by remember { mutableStateOf(false) }
    var busy by remember { mutableStateOf(false) }
    var result by remember { mutableStateOf<SaveResult?>(null) }
    val access = remember { hasStorageAccess(ctx) }
    BackHandler(onBack = onClose)

    Column(Modifier.fillMaxSize().systemBarsPadding().testTag("rc_panel")) {
        ScreenTopBar(stringResource(R.string.rc_title), onClose)
        if (items.isEmpty()) {
            Text(stringResource(R.string.rc_nothing), color = c.textMuted, modifier = Modifier.padding(20.dp).testTag("rc_nothing"))
            return@Column
        }
        if (!access) {
            Text(stringResource(R.string.rc_no_access), color = c.text, fontFamily = Inter, modifier = Modifier.padding(20.dp).testTag("rc_no_access"))
            TextButton(onClick = {
                ctx.startActivity(Intent(ctx, MainActivity::class.java).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)); onClose()
            }, modifier = Modifier.padding(horizontal = 12.dp)) { Text(stringResource(R.string.rc_open_app), color = c.gold) }
            return@Column
        }
        val known = items.filter { it.size >= 0 }.sumOf { it.size }
        SectionLabel(stringResource(R.string.rc_files_n, items.size, Format.size(ctx, known)), Modifier.padding(horizontal = 18.dp))
        LazyColumn(Modifier.weight(1f).padding(horizontal = 12.dp).testTag("rc_list")) {
            items(items) { it ->
                Row(Modifier.fillMaxWidth().padding(vertical = 8.dp).testTag("rc_item_${it.name}"), verticalAlignment = Alignment.CenterVertically) {
                    FileBadge(it.name.substringAfterLast('.', "").lowercase(), 26.dp)
                    Spacer(Modifier.width(12.dp))
                    Column(Modifier.weight(1f)) {
                        MiddleText(it.name, TextStyle(fontFamily = Inter, fontSize = 15.sp), c.text)
                        if (it.size >= 0) Text(Format.size(ctx, it.size), fontFamily = Inter, fontSize = 12.sp, color = c.textMuted)
                    }
                }
                HorizontalDivider(color = c.line)
            }
        }
        SectionLabel(stringResource(R.string.rc_to), Modifier.padding(horizontal = 18.dp, vertical = 6.dp))
        Row(
            Modifier.fillMaxWidth().padding(horizontal = 16.dp).clip(RoundedCornerShape(8.dp)).border(1.dp, c.line, RoundedCornerShape(8.dp))
                .clickable { picking = true }.padding(12.dp).testTag("rc_pick"),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            MiddleText(LocalFolders(primary, stringResource(R.string.bk_phone)).label(dir), TextStyle(fontFamily = Inter, fontSize = 15.sp), c.text, Modifier.weight(1f).testTag("rc_dir"))
            Spacer(Modifier.width(8.dp))
            Text(stringResource(R.string.pick_folder_short).uppercase(), style = LabelCaps, color = c.gold)
        }
        Row(
            Modifier.horizontalScroll(rememberScrollState()).padding(horizontal = 16.dp, vertical = 10.dp),
            horizontalArrangement = Arrangement.spacedBy(8.dp), verticalAlignment = Alignment.CenterVertically,
        ) {
            Text(stringResource(R.string.bk_if_exists), fontFamily = Inter, fontSize = 13.sp, color = c.textMuted)
            Chip(stringResource(R.string.bk_keep_both), conflict == Conflict.KEEP_BOTH, "rc_keep_both") { conflict = Conflict.KEEP_BOTH }
            Chip(stringResource(R.string.bk_overwrite), conflict == Conflict.OVERWRITE, "rc_overwrite") { conflict = Conflict.OVERWRITE }
            Chip(stringResource(R.string.bk_skip), conflict == Conflict.SKIP, "rc_skip") { conflict = Conflict.SKIP }
        }
        result?.let { r ->
            Text(
                stringResource(R.string.rc_saved, r.saved.size, r.skipped) + (r.error?.let { "\n$it" } ?: ""),
                color = if (r.failed == 0) c.gold else MaterialTheme.colorScheme.error, fontFamily = Inter, fontSize = 14.sp,
                modifier = Modifier.padding(horizontal = 18.dp).testTag("rc_done"),
            )
        }
        Row(Modifier.fillMaxWidth().padding(16.dp), horizontalArrangement = Arrangement.spacedBy(12.dp)) {
            if (result == null) {
                OutlinedButton(onClick = onClose, modifier = Modifier.weight(1f).height(52.dp), shape = RoundedCornerShape(50)) {
                    Text(stringResource(R.string.action_cancel).uppercase(), style = LabelCaps, color = c.text)
                }
                Button(
                    onClick = {
                        busy = true
                        scope.launch(Dispatchers.Main.immediate) {
                            val target = File(dir)
                            result = withContext(Dispatchers.IO) { IncomingLogic.save(items, target, conflict) }
                            Incoming.setLastDir(ctx, target.path)
                            busy = false
                        }
                    },
                    enabled = !busy,
                    modifier = Modifier.weight(1f).height(52.dp).testTag("rc_save"), shape = RoundedCornerShape(50),
                    colors = ButtonDefaults.buttonColors(containerColor = c.gold),
                ) {
                    if (busy) CircularProgressIndicator(Modifier.size(20.dp), color = c.background, strokeWidth = 2.dp)
                    else Text(stringResource(R.string.rc_save_n, items.size).uppercase(), style = LabelCaps, color = c.background)
                }
            } else {
                OutlinedButton(onClick = onClose, modifier = Modifier.weight(1f).height(52.dp).testTag("rc_close"), shape = RoundedCornerShape(50)) {
                    Text(stringResource(R.string.rc_close).uppercase(), style = LabelCaps, color = c.text)
                }
                Button(
                    onClick = { onShow(dir) },
                    modifier = Modifier.weight(1f).height(52.dp).testTag("rc_show"), shape = RoundedCornerShape(50),
                    colors = ButtonDefaults.buttonColors(containerColor = c.gold),
                ) { Text(stringResource(R.string.rc_show).uppercase(), style = LabelCaps, color = c.background) }
            }
        }
    }
    if (picking) {
        val start = File(dir).takeIf { it.isDirectory }?.path ?: primary
        FolderPickerDialog(
            remember { LocalFolders(primary, ctx.getString(R.string.bk_phone)) }, start,
            stringResource(R.string.pick_this_folder), onDismiss = { picking = false },
        ) { dir = it; picking = false }
    }
}

/** Öppna med → Milaffat: kopiera filen och visa den i rätt visare. */
@Composable
private fun ViewIncoming(intent: Intent, onClose: () -> Unit, onShow: (String) -> Unit) {
    val c = M.colors
    val ctx = LocalContext.current
    var file by remember { mutableStateOf<File?>(null) }
    var failure by remember { mutableStateOf<String?>(null) }
    LaunchedEffect(Unit) {
        onMain {
            val r = withContext(Dispatchers.IO) {
                runCatching { Incoming.viewed(ctx, intent)?.let { Incoming.toCache(ctx, it) } ?: throw java.io.IOException("?") }
            }
            r.onSuccess { file = it }.onFailure { failure = it.message ?: it.javaClass.simpleName }
        }
    }
    var saving by remember { mutableStateOf<File?>(null) }
    // Filtypen kan inte visas: bara "Spara", och Stäng stänger allt
    var onlySave by remember { mutableStateOf(false) }
    // Filer som öppnats inifrån ett arkiv
    val inner = remember { mutableStateListOf<String>() }
    val f = file
    when {
        failure != null -> Column(Modifier.fillMaxSize().systemBarsPadding()) {
            ScreenTopBar(stringResource(R.string.app_name), onClose)
            Text(stringResource(R.string.operation_failed, failure!!), color = c.textMuted, modifier = Modifier.padding(20.dp).testTag("rc_error"))
        }
        f == null -> Box(Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
            Column(horizontalAlignment = Alignment.CenterHorizontally) {
                CircularProgressIndicator(color = c.gold)
                Spacer(Modifier.height(12.dp))
                Text(stringResource(R.string.rc_loading), color = c.textMuted, fontFamily = Inter)
            }
        }
        saving != null -> {
            val s = saving!!
            SavePanel(listOf(IncomingItem(s.name, s.length()) { s.inputStream() }), onClose = { if (onlySave) onClose() else saving = null }, onShow = onShow)
        }
        else -> {
            val shown = inner.lastOrNull() ?: f.path
            val back: () -> Unit = { if (inner.isNotEmpty()) inner.removeAt(inner.lastIndex) else onClose() }
            Box(Modifier.fillMaxSize()) {
                Shown(shown, back, onOpenInner = { inner.add(it) }, onUnknown = { val fl = File(shown); if (inner.isNotEmpty()) inner.removeAt(inner.lastIndex) else onlySave = true; saving = fl })
                SmallFloatingActionButton(
                    onClick = { saving = File(shown) },
                    containerColor = c.gold,
                    modifier = Modifier.align(Alignment.BottomEnd).navigationBarsPadding().padding(20.dp).testTag("rc_save_copy"),
                ) {
                    Row(Modifier.padding(horizontal = 14.dp), verticalAlignment = Alignment.CenterVertically) {
                        Icon(Icons.Outlined.Download, null, tint = c.background)
                        Spacer(Modifier.width(6.dp))
                        Text(stringResource(R.string.rc_save_copy), color = c.background, fontFamily = Inter, fontSize = 14.sp)
                    }
                }
            }
        }
    }
}

/** Rätt visare för filen. Typer som Milaffat inte kan visa går direkt till "Spara". */
@Composable
private fun Shown(path: String, onBack: () -> Unit, onOpenInner: (String) -> Unit, onUnknown: () -> Unit) {
    val c = M.colors
    val ctx = LocalContext.current
    val name = File(path).name
    val ext = File(path).extension.lowercase()
    when {
        Archives.isArchive(name) -> ArchiveBrowser(remember(path) { ArchiveBrowse(path) }, onDismiss = onBack, onOpen = onOpenInner)
        ext in MediaFormats.audio -> {
            LaunchedEffect(path) { AudioPlayer.playFolder(ctx, path, listOf(path)) }
            Column(Modifier.fillMaxSize().systemBarsPadding().testTag("rc_audio")) {
                ScreenTopBar(name, onBack)
                Text(stringResource(R.string.rc_playing, name), color = c.text, fontFamily = Inter, modifier = Modifier.padding(20.dp))
            }
        }
        Certs.isCert(ext) -> {
            Box(Modifier.fillMaxSize().systemBarsPadding()) { ScreenTopBar(name, onBack) }
            CertDialog(path, onDismiss = onBack)
        }
        else -> when (Viewers.kindFor(ext)) {
            ViewerKind.IMAGE -> ImageViewerScreen(path, onBack)
            ViewerKind.PDF -> PdfViewerScreen(path, onBack)
            ViewerKind.TEXT -> TextEditorScreen(path, onBack)
            ViewerKind.VIDEO -> VideoPlayerScreen(path, onBack)
            ViewerKind.DOCX -> DocxViewerScreen(path, onBack)
            null -> LaunchedEffect(path) { onUnknown() }
        }
    }
}
