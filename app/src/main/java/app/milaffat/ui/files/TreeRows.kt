package app.milaffat.ui.files

import androidx.compose.foundation.ExperimentalFoundationApi
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.combinedClickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.material.icons.outlined.Description
import androidx.compose.material.icons.outlined.Folder
import androidx.compose.material.icons.automirrored.filled.ArrowRight
import androidx.compose.material.icons.filled.ArrowDropDown
import androidx.compose.material.icons.filled.Check
import androidx.compose.material.icons.outlined.PhoneAndroid
import androidx.compose.material.icons.outlined.SdCard
import androidx.compose.material.icons.outlined.Usb
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.Icon
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import app.milaffat.ui.components.MiddleText
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.LayoutDirection
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import app.milaffat.R
import app.milaffat.data.RowHeight
import app.milaffat.fs.FsEntry
import app.milaffat.fs.RootKind
import app.milaffat.ui.components.FileBadge
import app.milaffat.ui.components.FolderGlyph
import app.milaffat.ui.components.GoldRingIcon
import app.milaffat.ui.theme.Inter
import app.milaffat.ui.theme.M
import app.milaffat.ui.viewer.Viewers
import androidx.compose.ui.layout.ContentScale
import coil3.compose.AsyncImage

private val Indent = 16.dp

/** Indrag för en nivå: fullt för de fyra första nivåerna, sedan halvt så att djupa mappar får plats. */
fun indentFor(depth: Int): androidx.compose.ui.unit.Dp =
    if (depth <= 4) Indent * depth else Indent * 4 + (Indent / 2) * (depth - 4)

/** Bredd på allt i en rad utom namnet (indrag, pil, ikon, antal, ring). */
fun rowChrome(depth: Int, rowHeight: RowHeight): androidx.compose.ui.unit.Dp {
    val icon = when (rowHeight) { RowHeight.COMPACT -> 20.dp; RowHeight.MEDIUM -> 24.dp; RowHeight.LARGE -> 30.dp }
    val trailing = if (rowHeight == RowHeight.COMPACT) 64.dp else 0.dp
    return indentFor(depth) + 30.dp + icon + 10.dp + trailing + 8.dp + 36.dp + 10.dp
}

@Composable
fun RootRow(item: RootItem, focused: Boolean, onTap: () -> Unit, onArrow: () -> Unit) {
    val c = M.colors
    val ctx = LocalContext.current
    val r = item.root
    Row(
        Modifier
            .fillMaxWidth()
            .background(if (focused) c.surface else c.background)
            .clickable(onClick = onTap)
            .drawBehind { drawLine(c.line, Offset(0f, size.height), Offset(size.width, size.height), 1.dp.toPx()) }
            .padding(end = 12.dp, top = 12.dp, bottom = 12.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Arrow(item.expanded, onArrow)
        GoldRingIcon(
            when (r.kind) {
                RootKind.INTERNAL -> Icons.Outlined.PhoneAndroid
                RootKind.SD -> Icons.Outlined.SdCard
                RootKind.USB -> Icons.Outlined.Usb
            },
            size = 46.dp,
        )
        Spacer(Modifier.width(14.dp))
        Column(Modifier.weight(1f)) {
            Text(r.label, fontFamily = Inter, fontWeight = FontWeight.Medium, fontSize = 18.sp, color = c.text, maxLines = 1, overflow = TextOverflow.Ellipsis)
            if (r.total > 0) {
                val used = (r.total - r.free).coerceAtLeast(0)
                Text(
                    stringResource(R.string.storage_used, Format.size(ctx, used), Format.size(ctx, r.total)),
                    fontFamily = Inter, fontSize = 13.sp, color = c.textMuted, maxLines = 1, overflow = TextOverflow.Ellipsis,
                )
                Spacer(Modifier.height(5.dp))
                val frac = (used.toFloat() / r.total).coerceIn(0f, 1f)
                Box(Modifier.fillMaxWidth(0.9f).height(4.dp).background(c.line)) {
                    Box(Modifier.fillMaxHeight().fillMaxWidth(frac).background(c.gold))
                }
                Spacer(Modifier.height(3.dp))
                Text(
                    stringResource(R.string.storage_free, Format.size(ctx, r.free)),
                    fontFamily = Inter, fontSize = 12.sp, color = c.textMuted, maxLines = 1,
                )
            } else {
                Text(r.path, fontFamily = Inter, fontSize = 13.sp, color = c.textMuted, maxLines = 1, overflow = TextOverflow.Ellipsis)
            }
        }
    }
}

@Composable
private fun Arrow(expanded: Boolean, onClick: () -> Unit) {
    val c = M.colors
    Box(
        Modifier.size(width = 30.dp, height = 36.dp).clickable(onClick = onClick),
        contentAlignment = Alignment.Center,
    ) {
        Icon(
            if (expanded) Icons.Filled.ArrowDropDown else Icons.AutoMirrored.Filled.ArrowRight,
            null,
            tint = c.gold,
            modifier = Modifier.size(20.dp),
        )
    }
}

@OptIn(ExperimentalFoundationApi::class)
@Composable
fun EntryRow(
    item: EntryItem,
    rowHeight: RowHeight,
    selected: Boolean,
    focused: Boolean,
    onTap: () -> Unit,
    onLongPress: () -> Unit,
    onArrow: () -> Unit,
    onCheck: () -> Unit,
    /** Största bredd för namnet, eller null för hela namnet (när listan skrollas i sidled). */
    nameMaxWidth: androidx.compose.ui.unit.Dp? = null,
    /** Flyttar antal och ring så att de alltid syns vid högra kanten när listan skrollas i sidled. */
    pinShift: () -> Float = { 0f },
) {
    val c = M.colors
    val ctx = LocalContext.current
    val e = item.entry
    val height = when (rowHeight) {
        RowHeight.COMPACT -> 34.dp
        RowHeight.MEDIUM -> 46.dp
        RowHeight.LARGE -> 58.dp
    }
    val iconSize = when (rowHeight) {
        RowHeight.COMPACT -> 20.dp
        RowHeight.MEDIUM -> 24.dp
        RowHeight.LARGE -> 30.dp
    }
    val depth = item.depth
    Row(
        Modifier
            .fillMaxWidth()
            .height(height)
            .background(
                when {
                    selected -> c.selection
                    focused -> c.surface
                    else -> c.background
                }
            )
            .drawBehind {
                val rtl = layoutDirection == LayoutDirection.Rtl
                // Trädlinjer för varje nivå
                for (l in 0 until depth) {
                    val x0 = 15.dp.toPx() + indentFor(l).toPx()
                    val x = if (rtl) size.width - x0 else x0
                    drawLine(c.line, Offset(x, 0f), Offset(x, size.height), 1.dp.toPx())
                }
                if (focused) {
                    val w = 3.dp.toPx()
                    val x = if (rtl) size.width - w else 0f
                    drawRect(c.gold, topLeft = Offset(x, 0f), size = size.copy(width = w))
                }
            }
            .combinedClickable(onClick = onTap, onLongClick = onLongPress)
            .padding(start = indentFor(depth), end = 10.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        if (e.isDir) Arrow(item.expanded, onArrow) else Spacer(Modifier.width(30.dp))
        when {
            e.isDir -> FolderGlyph(iconSize)
            rowHeight != RowHeight.COMPACT && Viewers.isImageOrVideo(e.extension) -> Box(
                Modifier.size(iconSize).clip(RoundedCornerShape(4.dp)).background(c.line),
            ) {
                AsyncImage(
                    model = e.file,
                    contentDescription = null,
                    contentScale = ContentScale.Crop,
                    modifier = Modifier.fillMaxSize(),
                )
            }
            else -> FileBadge(e.extension, iconSize)
        }
        Spacer(Modifier.width(10.dp))
        val subtitle = if (e.isDir) folderSummary(e) else Format.date(e.modified) + " · " + Format.size(ctx, e.size)
        val rowBg = when {
            selected -> c.selection
            focused -> c.surface
            else -> c.background
        }
        val rtl = androidx.compose.ui.platform.LocalLayoutDirection.current == LayoutDirection.Rtl
        // Antal och ring ligger kvar vid högra kanten även när listan skrollas i sidled
        val pinned = Modifier.graphicsLayer { translationX = if (rtl) -pinShift() else pinShift() }.background(rowBg).testTag("pin_${e.name}")
        if (rowHeight == RowHeight.COMPACT) {
            MiddleText(
                e.name, nameStyle(rowHeight), c.text,
                modifier = Modifier.weight(1f).testTag("name_${e.name}"), maxWidth = nameMaxWidth ?: 10_000.dp,
            )
            Row(pinned.padding(start = 8.dp), verticalAlignment = Alignment.CenterVertically) {
                if (e.isDir) FolderCounts(e) else Text(Format.size(ctx, e.size), fontFamily = Inter, fontSize = 12.sp, color = c.textMuted, maxLines = 1)
                Spacer(Modifier.width(8.dp))
                CheckCircle(selected, onCheck)
            }
        } else {
            Column(Modifier.weight(1f)) {
                MiddleText(
                    e.name, nameStyle(rowHeight), c.text,
                    modifier = Modifier.testTag("name_${e.name}"), maxWidth = nameMaxWidth ?: 10_000.dp,
                )
                Text(subtitle, fontFamily = Inter, fontSize = 12.sp, color = c.textMuted, maxLines = 1, overflow = TextOverflow.Ellipsis)
            }
            Row(pinned.padding(start = 8.dp), verticalAlignment = Alignment.CenterVertically) { CheckCircle(selected, onCheck) }
        }
    }
}

/** Typsnittet för namn i listan (används också för att mäta hur brett listan behöver vara). */
fun nameStyle(rowHeight: RowHeight) = androidx.compose.ui.text.TextStyle(
    fontFamily = Inter,
    fontSize = when (rowHeight) { RowHeight.COMPACT -> 14.sp; RowHeight.MEDIUM -> 15.sp; RowHeight.LARGE -> 16.sp },
)

@Composable
fun CheckCircle(selected: Boolean, onClick: () -> Unit) {
    val c = M.colors
    Box(
        Modifier.size(36.dp).clip(CircleShape).clickable(onClick = onClick),
        contentAlignment = Alignment.Center,
    ) {
        Box(
            Modifier
                .size(22.dp)
                .clip(CircleShape)
                .background(if (selected) c.gold else c.background.copy(alpha = 0f))
                .border(1.5.dp, if (selected) c.gold else c.line, CircleShape),
            contentAlignment = Alignment.Center,
        ) {
            if (selected) Icon(Icons.Filled.Check, null, tint = c.card, modifier = Modifier.size(15.dp))
        }
    }
}

@Composable
fun InfoRow(item: InfoItem) {
    val c = M.colors
    Row(
        Modifier.fillMaxWidth().height(32.dp).padding(start = Indent * item.depth + 40.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        if (item.loading) {
            CircularProgressIndicator(Modifier.size(14.dp), color = c.gold, strokeWidth = 1.5.dp)
        } else {
            Text(stringResource(R.string.empty_folder), fontFamily = Inter, fontSize = 13.sp, color = c.textMuted)
        }
    }
}

@Composable
fun folderSummary(e: FsEntry): String {
    val parts = ArrayList<String>()
    if (e.folderCount > 0) parts += if (e.folderCount == 1) stringResource(R.string.one_folder) else stringResource(R.string.folders_count, e.folderCount)
    if (e.fileCount > 0) parts += if (e.fileCount == 1) stringResource(R.string.one_file) else stringResource(R.string.files_count, e.fileCount)
    return if (parts.isEmpty()) stringResource(R.string.empty_folder) else parts.joinToString(" · ")
}

/** Kompakt rad: antal undermappar och filer, var för sig med en liten ikon. */
@Composable
private fun FolderCounts(e: FsEntry) {
    val c = M.colors
    val desc = folderSummary(e)
    Row(verticalAlignment = Alignment.CenterVertically, modifier = Modifier.semantics(mergeDescendants = true) { contentDescription = desc }) {
        if (e.folderCount == 0 && e.fileCount == 0) {
            Text("0", fontFamily = Inter, fontSize = 12.sp, color = c.textMuted)
            return@Row
        }
        if (e.folderCount > 0) {
            Icon(Icons.Outlined.Folder, null, tint = c.textMuted, modifier = Modifier.size(12.dp))
            Text(" ${e.folderCount}", fontFamily = Inter, fontSize = 12.sp, color = c.textMuted)
        }
        if (e.folderCount > 0 && e.fileCount > 0) Spacer(Modifier.width(8.dp))
        if (e.fileCount > 0) {
            Icon(Icons.Outlined.Description, null, tint = c.textMuted, modifier = Modifier.size(12.dp))
            Text(" ${e.fileCount}", fontFamily = Inter, fontSize = 12.sp, color = c.textMuted)
        }
    }
}

@Composable
fun BreadcrumbChip(label: String, last: Boolean, onClick: () -> Unit) {
    val c = M.colors
    val shape = RoundedCornerShape(6.dp)
    Box(
        Modifier
            .clip(shape)
            .background(if (last) c.surface else c.card)
            .border(1.dp, if (last) c.gold else c.line, shape)
            .clickable(onClick = onClick)
            .padding(horizontal = 12.dp, vertical = 6.dp),
    ) {
        Text(label, fontFamily = Inter, fontWeight = if (last) FontWeight.SemiBold else FontWeight.Normal, fontSize = 14.sp, color = c.text, maxLines = 1)
    }
}
