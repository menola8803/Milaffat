package app.milaffat.ui.files

import android.widget.Toast
import androidx.activity.compose.BackHandler
import androidx.compose.foundation.ExperimentalFoundationApi
import androidx.compose.foundation.background
import androidx.compose.foundation.combinedClickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.Text
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties
import app.milaffat.R
import app.milaffat.fs.ArchiveItem
import app.milaffat.fs.Archives
import app.milaffat.fs.FileOps
import app.milaffat.fs.PasswordNeededException
import app.milaffat.ui.components.FastScrollbar
import app.milaffat.ui.components.FileBadge
import app.milaffat.ui.components.FolderGlyph
import app.milaffat.ui.components.MiddleText
import app.milaffat.ui.components.ScreenTopBar
import app.milaffat.ui.theme.Inter
import app.milaffat.ui.theme.M
import coil3.compose.AsyncImage
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import java.io.File

/** Läget i "Visa innehåll": ligger i ViewModel så att man kommer tillbaka hit efter att ha öppnat en fil. */
class ArchiveBrowse(val path: String) {
    var dir by mutableStateOf("")
    var password by mutableStateOf<CharArray?>(null)
    var cacheCleared = false
}

/** Var filer från "Visa innehåll" packas upp tillfälligt (rensas när arkivet öppnas igen). */
object ArchiveCache {
    fun dirFor(cacheDir: File, archive: File): File =
        File(cacheDir, "arkiv/" + Integer.toHexString((archive.absolutePath + archive.lastModified()).hashCode()))
}

private val imageExt = setOf("jpg", "jpeg", "png", "gif", "webp", "bmp", "heic", "heif")

/**
 * Visa innehåll i ett arkiv (ZIP, 7Z, RAR, TAR, TAR.GZ, GZ) som en mapp.
 * Tryck: öppna filen. Tryck länge: packa upp just den filen bredvid arkivet. Bilder visas som miniatyrer.
 */
@OptIn(ExperimentalFoundationApi::class)
@Composable
fun ArchiveBrowser(browse: ArchiveBrowse, onDismiss: () -> Unit, onOpen: (String) -> Unit) {
    val path = browse.path
    val c = M.colors
    val ctx = LocalContext.current
    val scope = rememberCoroutineScope()
    val archive = remember(path) { File(path) }
    val cache = remember(path) { ArchiveCache.dirFor(ctx.cacheDir, archive) }
    val lock = remember { Mutex() }
    var items by remember { mutableStateOf<List<ArchiveItem>?>(null) }
    var error by remember { mutableStateOf<String?>(null) }
    var dir by browse::dir
    var password by browse::password
    // Väntande åtgärd som behöver lösenord: (fel lösenord?, åtgärd)
    var askPw by remember { mutableStateOf<Pair<Boolean, (CharArray) -> Unit>?>(null) }
    var busy by remember { mutableStateOf(false) }

    fun load(pw: CharArray?) {
        // Huvudtrådens egen dispatcher: listan sätts alltid på huvudtråden när den är läst
        scope.launch(Dispatchers.Main.immediate) {
            try {
                items = withContext(Dispatchers.IO) { lock.withLock { Archives.list(archive, pw) } }
                error = null
            } catch (e: PasswordNeededException) {
                askPw = e.wrong to { p: CharArray -> password = p; load(p) }
            } catch (e: Exception) {
                if (e is kotlinx.coroutines.CancellationException) throw e
                error = e.message ?: e.javaClass.simpleName
            }
        }
    }
    LaunchedEffect(path) {
        if (!browse.cacheCleared) {
            browse.cacheCleared = true
            withContext(Dispatchers.IO) { cache.deleteRecursively() }
        }
        load(password)
    }

    // Toast alltid på huvudtråden (korutinen kan fortsätta på en annan tråd).
    fun toast(text: String) = androidx.core.content.ContextCompat.getMainExecutor(ctx).execute {
        Toast.makeText(ctx, text, Toast.LENGTH_LONG).show()
    }

    fun extract(item: ArchiveItem, target: File, then: (File) -> Unit) {
        scope.launch(Dispatchers.Main.immediate) {
            busy = true
            try {
                val out = withContext(Dispatchers.IO) { lock.withLock { Archives.extractOne(archive, item.path, target, password) } }
                then(out)
            } catch (e: PasswordNeededException) {
                askPw = e.wrong to { p: CharArray -> password = p; extract(item, target, then) }
            } catch (e: Exception) {
                if (e is kotlinx.coroutines.CancellationException) throw e
                android.util.Log.w("Milaffat", "Visa innehåll: ${item.path}", e)
                toast(ctx.getString(R.string.operation_failed, e.message ?: e.javaClass.simpleName))
            } finally {
                busy = false
            }
        }
    }

    fun cached(item: ArchiveItem) = Archives.safeTarget(cache, item.path)

    val goUp: () -> Unit = { if (dir.isEmpty()) onDismiss() else dir = dir.substringBeforeLast('/', "") }

    Dialog(onDismissRequest = onDismiss, properties = DialogProperties(usePlatformDefaultWidth = false, decorFitsSystemWindows = false)) {
        BackHandler(onBack = goUp)
        Column(Modifier.fillMaxSize().background(c.background).systemBarsPadding().testTag("arc_browser")) {
            ScreenTopBar(archive.name, goUp)
            MiddleText(
                "/" + dir,
                TextStyle(fontFamily = Inter, fontSize = 13.sp), c.textMuted,
                Modifier.padding(horizontal = 16.dp, vertical = 2.dp).testTag("arc_path"),
            )
            Text(
                stringResource(R.string.arc_browse_hint),
                color = c.textMuted, fontSize = 12.sp, fontFamily = Inter,
                modifier = Modifier.padding(horizontal = 16.dp, vertical = 4.dp),
            )
            val all = items
            when {
                error != null -> Box(Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
                    Text(stringResource(R.string.operation_failed, error!!), color = c.textMuted, modifier = Modifier.padding(24.dp))
                }
                all == null -> Box(Modifier.fillMaxSize(), contentAlignment = Alignment.Center) { CircularProgressIndicator(color = c.gold) }
                else -> {
                    val rows = remember(all, dir) { Archives.children(all, dir) }
                    val list = rememberLazyListState()
                    LaunchedEffect(dir) { list.scrollToItem(0) }
                    Box(Modifier.fillMaxSize()) {
                        LazyColumn(state = list, modifier = Modifier.fillMaxSize().testTag("arc_list")) {
                            items(rows, key = { it.path }) { item ->
                                val ext = item.name.substringAfterLast('.', "").lowercase()
                                Row(
                                    Modifier
                                        .fillMaxWidth()
                                        .combinedClickable(
                                            onClick = {
                                                if (item.isDir) dir = item.path
                                                else extract(item, cached(item)) { onOpen(it.absolutePath) }
                                            },
                                            onLongClick = {
                                                if (!item.isDir) {
                                                    val dest = FileOps.uniqueTarget(archive.parentFile ?: cache, item.name)
                                                    extract(item, dest) {
                                                        toast(ctx.getString(R.string.arc_extracted_one, it.name))
                                                    }
                                                }
                                            },
                                        )
                                        .padding(horizontal = 16.dp, vertical = 8.dp)
                                        .testTag("arc_item_${item.name}"),
                                    verticalAlignment = Alignment.CenterVertically,
                                ) {
                                    Box(Modifier.size(44.dp), contentAlignment = Alignment.Center) {
                                        when {
                                            item.isDir -> FolderGlyph(30.dp)
                                            ext in imageExt && item.size in 0..(25L shl 20) -> Thumb(item, password, cached(item), lock, archive)
                                            else -> FileBadge(ext, 30.dp)
                                        }
                                    }
                                    Spacer(Modifier.width(12.dp))
                                    Column(Modifier.weight(1f)) {
                                        MiddleText(item.name, TextStyle(fontFamily = Inter, fontSize = 15.sp), c.text)
                                        val info = if (item.isDir) {
                                            stringResource(R.string.arc_files_count, Archives.fileCount(all, item.path))
                                        } else listOfNotNull(
                                            item.size.takeIf { it >= 0 }?.let { Format.size(ctx, it) },
                                            item.time.takeIf { it > 0 }?.let { Format.date(it) },
                                        ).joinToString(" · ")
                                        Text(info, color = c.textMuted, fontSize = 12.sp, fontFamily = Inter)
                                    }
                                }
                            }
                        }
                        FastScrollbar(list, rows.size, Modifier.align(Alignment.CenterEnd).fillMaxHeight(), tag = "arc_scrollbar")
                        if (busy) CircularProgressIndicator(color = c.gold, modifier = Modifier.align(Alignment.Center))
                    }
                }
            }
        }
        askPw?.let { (wrong, then) ->
            ArchivePasswordDialog(archive.name, wrong, onDismiss = { askPw = null; if (items == null) onDismiss() }) { pw ->
                askPw = null
                then(pw)
            }
        }
    }
}

/** Miniatyr av en bild i arkivet: packas upp till cachen första gången. Skyddade bilder visas utan miniatyr tills lösenordet är givet. */
@Composable
private fun Thumb(item: ArchiveItem, password: CharArray?, target: File, lock: Mutex, archive: File) {
    var file by remember(item.path, password) { mutableStateOf(target.takeIf { it.exists() && it.length() > 0 }) }
    LaunchedEffect(item.path, password) {
        if (file == null) {
            file = withContext(Dispatchers.IO) {
                runCatching { lock.withLock { Archives.extractOne(archive, item.path, target, password) } }.getOrNull()
            }
        }
    }
    val f = file
    if (f == null) FileBadge(item.name.substringAfterLast('.', "").lowercase(), 30.dp)
    else AsyncImage(
        model = f,
        contentDescription = item.name,
        contentScale = ContentScale.Crop,
        modifier = Modifier.size(44.dp).clip(RoundedCornerShape(6.dp)).testTag("arc_thumb_${item.name}"),
    )
}
