@file:OptIn(androidx.compose.foundation.ExperimentalFoundationApi::class)
package app.milaffat.ui.storage

import app.milaffat.ui.components.MDialog
import app.milaffat.ui.components.DialogConfirm
import app.milaffat.ui.components.DialogDismiss
import app.milaffat.ui.components.FastScrollbar
import app.milaffat.ui.components.MiddleText
import androidx.compose.ui.text.TextStyle
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.combinedClickable
import androidx.compose.foundation.Canvas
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
import androidx.compose.material.icons.outlined.Check
import androidx.compose.material.icons.outlined.FilterNone
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import app.milaffat.R
import app.milaffat.fs.Category
import app.milaffat.fs.DupMode
import app.milaffat.ui.components.FileBadge
import app.milaffat.ui.components.ScreenTopBar
import app.milaffat.ui.components.SectionLabel
import app.milaffat.ui.files.Format
import app.milaffat.ui.theme.Inter
import app.milaffat.ui.theme.LabelCaps
import app.milaffat.ui.theme.M
import app.milaffat.ui.theme.Serif
import java.io.File

private val Navy = Color(0xFF14233A)

fun categoryColor(c: Category?): Color = when (c) {
    Category.VIDEO -> Color(0xFFC2456A)
    Category.IMAGES -> Color(0xFF3E84C6)
    Category.APPS -> Color(0xFF2DB872)
    Category.AUDIO -> Color(0xFFE07B39)
    Category.DOCUMENTS -> Color(0xFF2E6FD9)
    Category.ARCHIVES -> Color(0xFF7E5BD0)
    Category.OTHER -> Color(0xFFB79BE0)
    null -> Color(0xFFE6DED2)
}

private fun label(c: Category?) = when (c) {
    Category.VIDEO -> R.string.st_video
    Category.IMAGES -> R.string.st_images
    Category.APPS -> R.string.st_apps
    Category.AUDIO -> R.string.st_audio
    Category.DOCUMENTS -> R.string.st_docs
    Category.ARCHIVES -> R.string.st_archives
    Category.OTHER -> R.string.st_other
    null -> R.string.st_system
}

@Composable
private fun Card(modifier: Modifier = Modifier, bg: Color = M.colors.card, content: @Composable ColumnScope.() -> Unit) {
    val c = M.colors
    Column(
        modifier.padding(horizontal = 16.dp).fillMaxWidth().clip(RoundedCornerShape(12.dp)).background(bg)
            .border(1.dp, c.line, RoundedCornerShape(12.dp)),
        content = content,
    )
}

/** Lagringskarta: vad som tar plats, största filerna och vad som kan rensas. */
@Composable
fun StorageScreen(vm: StorageViewModel, onBack: () -> Unit, onDuplicates: () -> Unit, onShowFile: (String) -> Unit) {
    val c = M.colors
    val ctx = LocalContext.current
    val ui by vm.ui.collectAsStateWithLifecycle()
    LaunchedEffect(Unit) { if (ui.report == null) vm.scan() }

    Column(Modifier.fillMaxSize().background(c.background).systemBarsPadding().verticalScroll(rememberScrollState())) {
        ScreenTopBar(stringResource(R.string.st_title), onBack)
        val r = ui.report
        val used = ui.total - ui.free
        // Fördelning: filtyper + resten (system och appar)
        val parts: List<Pair<Category?, Long>> = buildList {
            if (r != null) {
                StorageViewModel.order.forEach { cat -> (r.bytes[cat] ?: 0L).takeIf { it > 0 }?.let { add(cat to it) } }
                val rest = used - r.bytes.values.sum()
                if (rest > 0) add(null to rest)
            }
        }
        Card(Modifier.testTag("st_map")) {
            Row(Modifier.padding(18.dp), verticalAlignment = Alignment.CenterVertically) {
                Box(Modifier.size(150.dp), contentAlignment = Alignment.Center) {
                    Canvas(Modifier.fillMaxSize()) {
                        val stroke = 24.dp.toPx()
                        val inset = stroke / 2
                        val arcSize = Size(size.width - stroke, size.height - stroke)
                        val sum = parts.sumOf { it.second }.coerceAtLeast(1)
                        if (parts.isEmpty()) {
                            drawArc(c.line, 0f, 360f, false, Offset(inset, inset), arcSize, style = Stroke(stroke))
                        }
                        var start = -90f
                        parts.forEach { (cat, b) ->
                            val sweep = 360f * b / sum
                            drawArc(categoryColor(cat), start, (sweep - 1.2f).coerceAtLeast(0.5f), false, Offset(inset, inset), arcSize, style = Stroke(stroke))
                            start += sweep
                        }
                    }
                    Column(horizontalAlignment = Alignment.CenterHorizontally) {
                        Text(Format.size(ctx, used), fontFamily = Serif, fontSize = 22.sp, color = c.text)
                        Text(stringResource(R.string.st_of, Format.size(ctx, ui.total)), fontFamily = Inter, fontSize = 13.sp, color = c.textMuted)
                    }
                }
                Spacer(Modifier.width(16.dp))
                Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                    if (ui.scanning || r == null) {
                        CircularProgressIndicator(Modifier.size(22.dp), color = c.gold, strokeWidth = 2.dp)
                        Text(stringResource(R.string.st_scanning, ui.scanned), fontFamily = Inter, fontSize = 13.sp, color = c.textMuted)
                    }
                    parts.forEach { (cat, b) ->
                        Row(verticalAlignment = Alignment.CenterVertically) {
                            Box(Modifier.size(12.dp).clip(RoundedCornerShape(3.dp)).background(categoryColor(cat)))
                            Spacer(Modifier.width(8.dp))
                            Text(stringResource(label(cat)), fontFamily = Inter, fontSize = 14.sp, lineHeight = 17.sp, color = c.text, modifier = Modifier.weight(1f).padding(end = 6.dp), maxLines = 2)
                            Text(Format.size(ctx, b), fontFamily = Inter, fontWeight = FontWeight.SemiBold, fontSize = 14.sp, color = c.text)
                        }
                    }
                }
            }
        }
        Spacer(Modifier.height(14.dp))
        if (r != null) {
            val apkBytes = r.apks.sumOf { it.size }
            Card(bg = c.surface) {
                Column(Modifier.padding(18.dp)) {
                    Text(
                        stringResource(R.string.st_free_up, Format.size(ctx, ui.dupBytes + apkBytes)),
                        fontFamily = Inter, fontWeight = FontWeight.SemiBold, fontSize = 18.sp, color = c.text,
                    )
                    Text(stringResource(R.string.st_free_up_sub, ui.dupCount, r.apks.size), fontFamily = Inter, fontSize = 14.sp, color = c.textMuted)
                    Spacer(Modifier.height(12.dp))
                    OutlinedButton(
                        onClick = onDuplicates, modifier = Modifier.fillMaxWidth().height(50.dp).testTag("st_review"),
                        shape = RoundedCornerShape(50), border = androidx.compose.foundation.BorderStroke(1.dp, c.gold),
                    ) { Text(stringResource(R.string.st_review).uppercase(), style = LabelCaps, color = c.text) }
                }
            }
            Spacer(Modifier.height(18.dp))
            SectionLabel(stringResource(R.string.st_largest), Modifier.padding(horizontal = 20.dp))
            Spacer(Modifier.height(8.dp))
            Card {
                r.largest.forEachIndexed { i, f ->
                    if (i > 0) HorizontalDivider(color = c.line)
                    Row(
                        Modifier.fillMaxWidth().clickable { onShowFile(f.path) }.padding(horizontal = 16.dp, vertical = 12.dp),
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        FileBadge(f.name.substringAfterLast('.', ""), 40.dp)
                        Spacer(Modifier.width(14.dp))
                        Column {
                            Text(f.name, fontFamily = Inter, fontSize = 16.sp, color = c.text, maxLines = 1, overflow = TextOverflow.Ellipsis)
                            val parent = File(f.path).parent.orEmpty().removePrefix("/storage/emulated/0").trimStart('/').ifEmpty { "/" }
                            Text("${Format.size(ctx, f.size)} · $parent", fontFamily = Inter, fontSize = 13.sp, color = c.textMuted, maxLines = 1, overflow = TextOverflow.Ellipsis)
                        }
                    }
                }
            }
        }
        Spacer(Modifier.height(24.dp))
    }
}

/** Dubblettsökaren. */
@Composable
fun DuplicatesScreen(vm: StorageViewModel, onBack: () -> Unit) {
    val c = M.colors
    val ctx = LocalContext.current
    val st by vm.dup.collectAsStateWithLifecycle()
    var confirm by remember { mutableStateOf(false) }
    var picking by remember { mutableStateOf(false) }
    LaunchedEffect(Unit) { if (st.groups.isEmpty() && !st.scanning) vm.findDuplicates() }
    if (picking) {
        val root = remember { vm.storageRoot() }
        app.milaffat.ui.components.FolderPickerDialog(
            start = st.folder ?: root, root = root, confirmLabel = stringResource(R.string.search_here),
            onDismiss = { picking = false },
        ) { picked -> picking = false; vm.pickFolder(picked) }
    }
    val dupCount = st.groups.sumOf { it.files.size - 1 }

    Column(Modifier.fillMaxSize().background(c.background).systemBarsPadding()) {
        ScreenTopBar(stringResource(R.string.dup_title), onBack)
        val dupList = rememberLazyListState()
        Box(Modifier.weight(1f)) {
        LazyColumn(Modifier.fillMaxSize().testTag("dup_list"), state = dupList, contentPadding = PaddingValues(bottom = 16.dp)) {
            item {
                Card(bg = c.surface) {
                    Row(Modifier.padding(18.dp), verticalAlignment = Alignment.CenterVertically) {
                        Box(Modifier.size(60.dp).border(1.5.dp, c.gold, CircleShape), contentAlignment = Alignment.Center) {
                            Icon(Icons.Outlined.FilterNone, null, tint = c.gold, modifier = Modifier.size(26.dp))
                        }
                        Spacer(Modifier.width(16.dp))
                        Column {
                            Text(
                                stringResource(R.string.dup_can_free, Format.size(ctx, st.groups.sumOf { it.wasted })),
                                fontFamily = Serif, fontSize = 24.sp, color = c.text,
                            )
                            Text(
                                stringResource(R.string.dup_summary, dupCount, st.groups.size, st.checked),
                                fontFamily = Inter, fontSize = 14.sp, color = c.textMuted,
                            )
                        }
                    }
                }
                Spacer(Modifier.height(14.dp))
                // Var det söks: hela lagringen eller mappen som var öppen
                SectionLabel(stringResource(R.string.dup_where), Modifier.padding(horizontal = 20.dp))
                Row(
                    Modifier.padding(horizontal = 16.dp, vertical = 10.dp).horizontalScrollSafe(),
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                ) {
                    val folders = (listOfNotNull(st.suggested, st.folder) + st.recent).distinct()
                    val choices = listOf<Pair<String?, String>>(null to stringResource(R.string.search_everywhere)) + folders.map { it to java.io.File(it).name }
                    choices.forEach { (path, label) ->
                        val sel = st.folder == path
                        Box(
                            Modifier.clip(RoundedCornerShape(4.dp)).background(if (sel) c.surface else c.background)
                                .border(1.dp, c.line, RoundedCornerShape(4.dp))
                                .drawBehind { if (sel) drawRect(c.gold, size = size.copy(height = 3.dp.toPx())) }
                                .clickable { vm.setFolder(path) }.padding(horizontal = 14.dp, vertical = 10.dp)
                                .testTag(if (path == null) "dup_all" else if (path == st.suggested) "dup_folder" else "dup_recent_${java.io.File(path).name}"),
                        ) { Text(label, fontFamily = Inter, fontSize = 14.sp, color = c.text, maxLines = 1) }
                    }
                    Box(
                        Modifier.clip(RoundedCornerShape(4.dp)).border(1.dp, c.gold, RoundedCornerShape(4.dp))
                            .clickable { picking = true }.padding(horizontal = 14.dp, vertical = 10.dp).testTag("dup_pick"),
                    ) { Text(stringResource(R.string.pick_folder_short), fontFamily = Inter, fontSize = 14.sp, color = c.gold, maxLines = 1) }
                }
                Spacer(Modifier.height(6.dp))
                SectionLabel(stringResource(R.string.dup_compare), Modifier.padding(horizontal = 20.dp))
                Row(
                    Modifier.padding(horizontal = 16.dp, vertical = 10.dp).horizontalScrollSafe(),
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                ) {
                    listOf(
                        DupMode.CONTENT to R.string.dup_content, DupMode.NAME to R.string.dup_name,
                        DupMode.SIZE to R.string.dup_size, DupMode.SIMILAR_IMAGES to R.string.dup_similar,
                    ).forEach { (m, res) ->
                        val sel = st.mode == m
                        Box(
                            Modifier.clip(RoundedCornerShape(4.dp)).background(if (sel) c.surface else c.background)
                                .border(1.dp, c.line, RoundedCornerShape(4.dp))
                                .drawBehind { if (sel) drawRect(c.gold, size = size.copy(height = 3.dp.toPx())) }
                                .clickable { vm.findDuplicates(m) }.padding(horizontal = 14.dp, vertical = 10.dp),
                        ) { Text(stringResource(res).uppercase(), style = LabelCaps, color = c.text, maxLines = 1) }
                    }
                }
                Row(Modifier.padding(horizontal = 20.dp, vertical = 4.dp), verticalAlignment = Alignment.CenterVertically) {
                    Text(stringResource(R.string.dup_keep_auto) + " ", fontFamily = Inter, fontSize = 15.sp, color = c.textMuted)
                    Text(
                        stringResource(if (st.keepNewest) R.string.dup_newest else R.string.dup_oldest),
                        fontFamily = Inter, fontWeight = FontWeight.Bold, fontSize = 15.sp, color = c.text,
                        modifier = Modifier.clickable { vm.setKeepNewest(!st.keepNewest) },
                    )
                    Spacer(Modifier.weight(1f))
                    Text(
                        stringResource(R.string.dup_select_all).uppercase(), style = LabelCaps, color = c.gold,
                        modifier = Modifier.clickable { vm.selectAll() },
                    )
                }
                Spacer(Modifier.height(8.dp))
                if (st.scanning) {
                    Row(Modifier.padding(20.dp), verticalAlignment = Alignment.CenterVertically) {
                        CircularProgressIndicator(Modifier.size(22.dp), color = c.gold, strokeWidth = 2.dp)
                        Spacer(Modifier.width(12.dp))
                        Text(stringResource(R.string.st_scanning, st.checked), color = c.textMuted, fontFamily = Inter)
                    }
                } else if (st.groups.isEmpty()) {
                    Text(stringResource(R.string.dup_none), color = c.textMuted, fontFamily = Inter, modifier = Modifier.padding(20.dp))
                }
                st.lastDeleted?.let {
                    Text(stringResource(R.string.dup_deleted, it), color = c.gold, fontFamily = Inter, modifier = Modifier.padding(horizontal = 20.dp, vertical = 6.dp))
                }
            }
            items(st.groups, key = { it.key + it.files.size }) { g ->
                Card(Modifier.padding(bottom = 12.dp)) {
                    Row(Modifier.padding(start = 18.dp, end = 18.dp, top = 14.dp, bottom = 4.dp)) {
                        Text(g.files.first().name, fontFamily = Inter, fontWeight = FontWeight.SemiBold, fontSize = 16.sp, color = c.text, modifier = Modifier.weight(1f), maxLines = 1, overflow = TextOverflow.Ellipsis)
                        Text("${g.files.size} × ${Format.size(ctx, g.size)}", fontFamily = Inter, fontSize = 14.sp, color = c.textMuted)
                    }
                    g.files.forEach { f ->
                        val sel = f.path in st.selected
                        var full by remember(f.path) { mutableStateOf(false) }
                        Row(
                            Modifier.fillMaxWidth()
                                .combinedClickable(onClick = { vm.toggle(f.path) }, onLongClick = { full = !full })
                                .padding(horizontal = 14.dp, vertical = 8.dp)
                                .testTag("dup_row_${f.path}"),
                            verticalAlignment = Alignment.CenterVertically,
                        ) {
                            Box(
                                Modifier.size(28.dp).clip(CircleShape).background(if (sel) c.gold else Color.Transparent)
                                    .border(1.dp, if (sel) c.gold else c.line, CircleShape),
                                contentAlignment = Alignment.Center,
                            ) { if (sel) Icon(Icons.Outlined.Check, null, tint = Color.White, modifier = Modifier.size(16.dp)) }
                            Spacer(Modifier.width(10.dp))
                            FileBadge(f.name.substringAfterLast('.', ""), 36.dp)
                            Spacer(Modifier.width(10.dp))
                            Column(Modifier.weight(1f)) {
                                // Filnamnet först (kortas i mitten så att ändelsen syns), sedan mappen. Håll inne för hela sökvägen.
                                val folder = f.path.substringBeforeLast('/', "").removePrefix("/storage/emulated/0").trimStart('/').ifEmpty { "/" }
                                MiddleText(f.name, TextStyle(fontFamily = Inter, fontSize = 15.sp), c.text, Modifier.testTag("dup_name_${f.path}"))
                                if (full) {
                                    Text(folder, fontFamily = Inter, fontSize = 13.sp, color = c.textMuted, modifier = Modifier.testTag("dup_full_${f.path}"))
                                } else {
                                    MiddleText(folder, TextStyle(fontFamily = Inter, fontSize = 13.sp), c.textMuted)
                                }
                                Text(Format.fullDate(f.modified), fontFamily = Inter, fontSize = 13.sp, color = c.textMuted)
                            }
                            if (!sel) {
                                Text(
                                    stringResource(R.string.dup_keep).uppercase(), style = LabelCaps, color = c.textMuted,
                                    modifier = Modifier.border(1.dp, c.line, RoundedCornerShape(3.dp)).clickable { vm.keep(f.path) }
                                        .padding(horizontal = 8.dp, vertical = 5.dp),
                                )
                            }
                        }
                    }
                    Spacer(Modifier.height(8.dp))
                }
            }
        }
        FastScrollbar(dupList, modifier = Modifier.align(Alignment.CenterEnd).fillMaxHeight(), tag = "dup_scrollbar")
        }
        Row(Modifier.fillMaxWidth().padding(16.dp), horizontalArrangement = Arrangement.spacedBy(12.dp)) {
            OutlinedButton(onClick = onBack, modifier = Modifier.weight(1f).height(52.dp), shape = RoundedCornerShape(50)) {
                Text(stringResource(R.string.action_back).uppercase(), style = LabelCaps, color = c.text)
            }
            Button(
                onClick = { confirm = true }, enabled = st.selected.isNotEmpty() && !st.deleting,
                modifier = Modifier.weight(1f).height(52.dp).testTag("dup_delete"), shape = RoundedCornerShape(50),
                colors = ButtonDefaults.buttonColors(containerColor = Navy),
            ) { Text(stringResource(R.string.dup_delete_n, st.selected.size).uppercase(), style = LabelCaps, color = Color.White) }
        }
    }
    if (confirm) {
        MDialog(
            onDismissRequest = { confirm = false },
            containerColor = c.card,
            title = { Text(stringResource(R.string.dup_delete_q, st.selected.size, Format.size(ctx, st.selectedBytes)), fontFamily = Serif, color = c.text) },
            confirmButton = {
                DialogConfirm(onClick = { confirm = false; vm.deleteSelected() }) {
                    Text(stringResource(R.string.action_delete).uppercase())
                }
            },
            dismissButton = { DialogDismiss(onClick = { confirm = false }) { Text(stringResource(R.string.action_cancel).uppercase()) } },
        )
    }
}

@Composable
private fun Modifier.horizontalScrollSafe(): Modifier = this.then(Modifier.horizontalScroll(rememberScrollState()))
