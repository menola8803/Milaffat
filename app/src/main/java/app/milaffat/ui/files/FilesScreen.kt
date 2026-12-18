package app.milaffat.ui.files

import android.app.Activity
import android.widget.Toast
import androidx.activity.compose.BackHandler
import androidx.compose.foundation.background
import app.milaffat.ui.components.FastScrollbar
import androidx.compose.runtime.derivedStateOf
import androidx.compose.foundation.horizontalScroll
import androidx.compose.ui.draw.clip
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.outlined.ArrowBack
import androidx.compose.material.icons.automirrored.outlined.DriveFileMove
import androidx.compose.material.icons.automirrored.outlined.Sort
import androidx.compose.material.icons.outlined.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.draw.rotate
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.hapticfeedback.HapticFeedbackType
import androidx.compose.ui.layout.layout
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalHapticFeedback
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Constraints
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import app.milaffat.R
import app.milaffat.data.Settings
import app.milaffat.fs.FsEntry
import app.milaffat.fs.Intents
import app.milaffat.ui.components.CircleButton
import app.milaffat.ui.components.FileBadge
import app.milaffat.ui.components.FolderGlyph
import app.milaffat.ui.theme.Inter
import app.milaffat.ui.theme.LabelCaps
import app.milaffat.ui.theme.M
import app.milaffat.ui.theme.Serif
import app.milaffat.ui.viewer.ViewerKind
import app.milaffat.ui.viewer.Viewers
import kotlinx.coroutines.delay
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import app.milaffat.media.AudioPlayer
import app.milaffat.media.MediaFormats
import app.milaffat.ui.player.MiniPlayer
import java.io.File

private sealed interface FileDialog {
    /** Ny fil eller mapp i [dir]. [folderOnly]: bara mapp (från nedre fältet). */
    data class New(val dir: String, val folderOnly: Boolean = false) : FileDialog
    data class Rename(val path: String) : FileDialog
    data object Delete : FileDialog
    data class Transfer(val move: Boolean, val target: String) : FileDialog
    data object Sort : FileDialog
    data class Details(val entries: List<FsEntry>) : FileDialog
    data class Archive(val path: String) : FileDialog
    data class OpenChoice(val path: String) : FileDialog
    data class OpenWithPick(val path: String, val allowMilaffat: Boolean = true) : FileDialog
    data class Cert(val path: String) : FileDialog
    data class CreateArchive(val locked: Boolean = false) : FileDialog
}

@Composable
fun FilesScreen(
    vm: FilesViewModel,
    onOpenSettings: () -> Unit,
    onOpenAbout: () -> Unit,
    onOpenViewer: (ViewerKind, String) -> Unit,
    onOpenWifi: () -> Unit,
    onOpenNetwork: () -> Unit = {},
    onOpenTv: (String?) -> Unit = {},
    onOpenStorage: () -> Unit = {},
    /** Mappen som är markerad eller öppen, eller null. */
    onOpenDuplicates: (String?) -> Unit = {},
    onOpenVault: (List<String>) -> Unit = {},
    onOpenBackup: () -> Unit = {},
) {
    val c = M.colors
    val ctx = LocalContext.current
    val haptic = LocalHapticFeedback.current
    val settings by Settings.state.collectAsStateWithLifecycle()
    val trees by vm.trees.collectAsStateWithLifecycle()
    val panels by vm.panels.collectAsStateWithLifecycle()
    val active by vm.active.collectAsStateWithLifecycle()
    val progress by vm.progress.collectAsStateWithLifecycle()
    val roots by vm.roots.collectAsStateWithLifecycle()
    var dialog by remember { mutableStateOf<FileDialog?>(null) }
    var searchOpen by rememberSaveable { mutableStateOf(false) }
    val snackbar = remember { SnackbarHostState() }
    val scope = rememberCoroutineScope()

    LaunchedEffect(Unit) {
        vm.messages.collect { m ->
            if (m.haptic && Settings.state.value.vibrate) haptic.performHapticFeedback(HapticFeedbackType.LongPress)
            snackbar.currentSnackbarData?.dismiss()
            val text = ctx.getString(m.res, *m.args.toTypedArray())
            // Visa i egen korutin så att nästa meddelande ersätter det gamla direkt
            scope.launch { snackbar.showSnackbar(text) }
        }
    }

    // Bakåt: avmarkera, stäng sök, gå upp, och till sist stäng (ev. efter två tryck)
    var lastBack by remember { mutableLongStateOf(0L) }
    BackHandler {
        val p = panels[active]
        when {
            searchOpen -> { searchOpen = false; vm.clearSearch() }
            p.selection.isNotEmpty() -> vm.clearSelection()
            p.focus != null -> vm.up()
            settings.backTwice && System.currentTimeMillis() - lastBack > 2000 -> {
                lastBack = System.currentTimeMillis()
                Toast.makeText(ctx, R.string.press_back_again, Toast.LENGTH_SHORT).show()
            }
            else -> (ctx as? Activity)?.finish()
        }
    }

    val activeSel = panels[active].selection
    val crumbs = remember(panels, active, roots) { vm.crumbs(active) }
    val otherCrumbs = remember(panels, active, roots) { vm.crumbs(1 - active) }

    // Milaffats eget sätt att öppna filen (visare, spelare, arkiv eller frågan för okända typer)
    val openInMilaffat: (String) -> Unit = { path ->
        val f = File(path)
        val ext = f.extension.lowercase()
        val kind = Viewers.kindFor(ext)
        when {
            app.milaffat.fs.Archives.isArchive(f.name) -> dialog = FileDialog.Archive(path)
            ext in MediaFormats.audio -> scope.launch {
                val list = withContext(Dispatchers.IO) { MediaFormats.siblings(path, MediaFormats.audio) }
                AudioPlayer.playFolder(ctx, path, list)
            }
            kind != null -> onOpenViewer(kind, path)
            // Certifikat och filtyper som Android inte känner till: fråga hur filen ska öppnas.
            app.milaffat.fs.Certs.isCert(ext) || OpenRouting.unknown(ext) -> dialog = FileDialog.OpenChoice(path)
            else -> Intents.open(ctx, f)
        }
    }
    // Följ valet under Inställningar → Öppna filer med
    val openFile: (String) -> Unit = { path ->
        val f = File(path)
        val ext = f.extension.lowercase()
        val choice = app.milaffat.fs.OpenWith.get(ext)
        when (app.milaffat.fs.OpenWithLogic.decide(choice, app.milaffat.fs.OpenWith.milaffatCan(ext)) { app.milaffat.fs.OpenWith.installed(ctx, it) }) {
            app.milaffat.fs.OpenDecision.APP ->
                if (!app.milaffat.fs.OpenWith.launch(ctx, f, (choice as app.milaffat.fs.OpenWithChoice.App).app)) dialog = FileDialog.OpenWithPick(path)
            app.milaffat.fs.OpenDecision.ASK -> dialog = FileDialog.OpenWithPick(path)
            else -> openInMilaffat(path)
        }
    }

    fun requireSelection(): Boolean {
        if (activeSel.isEmpty()) {
            Toast.makeText(ctx, R.string.select_first, Toast.LENGTH_SHORT).show()
            return false
        }
        return true
    }

    val actions = ToolbarActions(
        up = { vm.up() },
        new = {
            // En markerad mapp: skapa inuti den. Annars i mappen som är vald i trädet.
            val dir = activeSel.singleOrNull()?.takeIf { File(it).isDirectory } ?: panels[active].focus
            if (dir == null) Toast.makeText(ctx, R.string.select_folder_first, Toast.LENGTH_SHORT).show()
            else dialog = FileDialog.New(dir)
        },
        newFolder = { activeSel.singleOrNull()?.takeIf { File(it).isDirectory }?.let { dialog = FileDialog.New(it, folderOnly = true) } },
        rename = { if (requireSelection()) dialog = FileDialog.Rename(activeSel.first()) },
        copy = { vm.transferTarget()?.let { dialog = FileDialog.Transfer(false, it) } },
        move = { vm.transferTarget()?.let { dialog = FileDialog.Transfer(true, it) } },
        share = { if (requireSelection()) Intents.share(ctx, activeSel.map { File(it) }) },
        delete = { if (requireSelection()) dialog = FileDialog.Delete },
        pack = { if (requireSelection()) dialog = FileDialog.CreateArchive() },
        lock = { if (requireSelection()) dialog = FileDialog.CreateArchive(locked = true) },
        selectAll = { vm.selectAll() },
        details = {
            if (requireSelection()) vm.selectedEntries().takeIf { it.isNotEmpty() }?.let { dialog = FileDialog.Details(it) }
        },
        toggleHidden = { Settings.update { it.copy(showHidden = !it.showHidden) } },
        sort = { dialog = FileDialog.Sort },
        search = { if (searchOpen) { searchOpen = false; vm.clearSearch() } else searchOpen = true },
        refresh = { vm.reloadAll() },
        settings = onOpenSettings,
        wifi = onOpenWifi,
        network = onOpenNetwork,
        storage = onOpenStorage,
        duplicates = {
            val dirSel = vm.selectedEntries().singleOrNull { it.isDir }?.path
            onOpenDuplicates(dirSel ?: panels[active].focus)
        },
        backup = onOpenBackup,
        vault = { onOpenVault(activeSel.toList()); if (activeSel.isNotEmpty()) vm.clearSelection() },
        tv = { onOpenTv(vm.selectedEntries().firstOrNull { !it.isDir }?.path) },
    )

    Scaffold(
        containerColor = c.background,
        contentWindowInsets = WindowInsets(0),
        snackbarHost = { SnackbarHost(snackbar) },
    ) { pad ->
        Column(
            Modifier
                .fillMaxSize()
                .padding(pad)
                .systemBarsPadding(),
        ) {
            // Rubrik
            Row(
                Modifier.fillMaxWidth().padding(start = 18.dp, end = 12.dp, top = 8.dp, bottom = 6.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Text(
                    stringResource(R.string.app_name),
                    fontFamily = Serif, fontWeight = FontWeight.Bold, fontSize = 28.sp, color = c.text,
                    modifier = Modifier.weight(1f),
                )
                // Samma knapp öppnar och stänger sökningen
                CircleButton(
                    if (searchOpen) Icons.Outlined.SearchOff else Icons.Outlined.Search,
                    stringResource(if (searchOpen) R.string.search_close else R.string.action_search),
                ) { if (searchOpen) { searchOpen = false; vm.clearSearch() } else searchOpen = true }
                Spacer(Modifier.width(8.dp))
                var menu by remember { mutableStateOf(false) }
                Box {
                    CircleButton(Icons.Outlined.MoreVert, stringResource(R.string.action_more)) { menu = true }
                    DropdownMenu(expanded = menu, onDismissRequest = { menu = false }) {
                        DropdownMenuItem(text = { Text(stringResource(R.string.action_refresh)) }, onClick = { menu = false; vm.reloadAll() })
                        DropdownMenuItem(text = { Text(stringResource(R.string.net_title)) }, onClick = { menu = false; onOpenNetwork() })
                        DropdownMenuItem(text = { Text(stringResource(R.string.wifi_title)) }, onClick = { menu = false; onOpenWifi() })
                        DropdownMenuItem(text = { Text(stringResource(R.string.action_settings)) }, onClick = { menu = false; onOpenSettings() })
                        DropdownMenuItem(text = { Text(stringResource(R.string.about_title)) }, onClick = { menu = false; onOpenAbout() })
                    }
                }
            }
            // Aktiv panel + brödsmulor
            Row(
                Modifier.fillMaxWidth().background(c.background).padding(start = 18.dp, bottom = 8.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Text(stringResource(R.string.active_panel).uppercase(), style = LabelCaps, color = c.gold)
                Spacer(Modifier.width(12.dp))
                val crumbState = rememberLazyListState()
                LaunchedEffect(crumbs.size) { if (crumbs.isNotEmpty()) crumbState.scrollToItem(crumbs.size - 1) }
                LazyRow(
                    state = crumbState,
                    horizontalArrangement = Arrangement.spacedBy(6.dp),
                    contentPadding = PaddingValues(end = 12.dp),
                    modifier = Modifier.weight(1f),
                ) {
                    itemsIndexed(crumbs, key = { _, cr -> cr.path }) { i, cr ->
                        BreadcrumbChip(cr.label, i == crumbs.lastIndex) { vm.focus(active, cr.path) }
                    }
                }
            }
            HorizontalDivider(color = c.line)
            UpdateBanner(onOpen = onOpenAbout)

            BoxWithConstraints(Modifier.weight(1f).fillMaxWidth()) {
                val wide = maxWidth >= 600.dp && settings.dualPane
                Row(Modifier.fillMaxSize()) {
                    if (wide) {
                        for (i in 0..1) {
                            PanelColumn(
                                vm = vm, panel = i, rows = trees[i], state = panels[i], rowHeight = settings.rowHeight,
                                header = true, isActive = i == active,
                                onOpenFile = openFile,
                                modifier = Modifier.weight(1f),
                            )
                            if (i == 0) VerticalDivider(color = c.line)
                        }
                    } else {
                        OtherPanelTab(
                            label = stringResource(R.string.other_panel) +
                                (if (otherCrumbs.isNotEmpty()) " · " + otherCrumbs.joinToString(" › ") { it.label } else ""),
                            onSwitch = { vm.switchPanel() },
                        )
                        if (searchOpen) {
                            SearchPanel(vm, Modifier.weight(1f), onClose = { searchOpen = false; vm.clearSearch() }) { path ->
                                searchOpen = false
                                vm.clearSearch()
                                vm.reveal(active, path)
                            }
                        } else {
                            PanelColumn(
                                vm = vm, panel = active, rows = trees[active], state = panels[active], rowHeight = settings.rowHeight,
                                header = false, isActive = true,
                                onOpenFile = openFile,
                                modifier = Modifier.weight(1f),
                            )
                        }
                    }
                    Toolbar(actions, hasSelection = activeSel.isNotEmpty(), showHidden = settings.showHidden)
                }
                if (wide && searchOpen) {
                    Box(Modifier.fillMaxSize().background(c.background)) {
                        SearchPanel(vm, Modifier.fillMaxSize(), onClose = { searchOpen = false; vm.clearSearch() }) { path ->
                            searchOpen = false
                            vm.clearSearch()
                            vm.reveal(active, path)
                        }
                    }
                }
            }

            MiniPlayer()
            if (activeSel.isNotEmpty()) {
                SelectionBar(
                    count = activeSel.size,
                    oneFolder = activeSel.singleOrNull()?.let { File(it).isDirectory } == true,
                    bytes = vm.selectedEntries().filter { !it.isDir }.sumOf { it.size },
                    actions = actions,
                    onClear = { vm.clearSelection() },
                )
            }
        }
    }

    progress?.let { ProgressDialog(it) { vm.cancelOp() } }

    when (val d = dialog) {
        null -> {}
        is FileDialog.New -> NameDialog(
            title = stringResource(if (d.folderOnly) R.string.new_folder else R.string.action_new),
            initial = stringResource(R.string.new_folder),
            confirm = stringResource(R.string.action_create),
            showKindChoice = !d.folderOnly,
            subtitle = stringResource(R.string.new_in, vm.placeLabel(d.dir)),
            onDismiss = { dialog = null },
        ) { name, folder -> dialog = null; vm.create(d.dir, name, folder) }
        is FileDialog.Rename -> NameDialog(
            title = stringResource(R.string.action_rename),
            initial = File(d.path).name,
            confirm = stringResource(R.string.action_ok),
            onDismiss = { dialog = null },
        ) { name, _ -> dialog = null; vm.rename(d.path, name) }
        FileDialog.Delete -> ConfirmDialog(
            title = stringResource(R.string.action_delete),
            text = stringResource(R.string.delete_confirm, activeSel.size),
            confirm = stringResource(R.string.action_delete),
            onDismiss = { dialog = null },
        ) { dialog = null; vm.delete() }
        is FileDialog.Transfer -> {
            val targetLabel = vm.rootOf(d.target)?.let { root ->
                (listOf(root.label) + d.target.removePrefix(root.path).trim('/').split('/').filter { it.isNotEmpty() })
                    .joinToString(" › ")
            } ?: d.target
            ConfirmDialog(
                title = stringResource(if (d.move) R.string.action_move else R.string.action_copy),
                text = stringResource(if (d.move) R.string.move_to else R.string.copy_to, activeSel.size, targetLabel),
                confirm = stringResource(if (d.move) R.string.action_move else R.string.action_copy),
                onDismiss = { dialog = null },
            ) { dialog = null; vm.transfer(d.move) }
        }
        FileDialog.Sort -> SortDialog(settings) { dialog = null }
        is FileDialog.Details -> DetailsDialog(d.entries) { dialog = null }
        is FileDialog.Archive -> ArchiveDialog(
            name = File(d.path).name,
            onDismiss = { dialog = null },
            onShowContents = { dialog = null; vm.browse = ArchiveBrowse(d.path) },
            onUnpackHere = { dialog = null; vm.unpack(d.path, toOther = false) },
            onUnpackOther = { dialog = null; vm.unpack(d.path, toOther = true) },
            onOpenExternal = { dialog = FileDialog.OpenWithPick(d.path, allowMilaffat = false) },
        )
        is FileDialog.OpenChoice -> OpenChoiceDialog(
            name = File(d.path).name,
            cert = app.milaffat.fs.Certs.isCert(File(d.path).extension),
            onDismiss = { dialog = null },
            onCert = { dialog = FileDialog.Cert(d.path) },
            onText = { dialog = null; onOpenViewer(app.milaffat.ui.viewer.ViewerKind.TEXT, d.path) },
            onOther = { dialog = FileDialog.OpenWithPick(d.path, allowMilaffat = false) },
        )
        is FileDialog.OpenWithPick -> app.milaffat.ui.settings.OpenWithPicker(
            d.path,
            onDismiss = { dialog = null },
            onMilaffat = if (d.allowMilaffat && app.milaffat.fs.OpenWith.milaffatCan(File(d.path).extension)) ({ dialog = null; openInMilaffat(d.path) }) else null,
        )
        is FileDialog.Cert -> CertDialog(d.path) { dialog = null }
        is FileDialog.CreateArchive -> {
            val sel = vm.selectedEntries()
            CreateArchiveDialog(
                locked = d.locked,
                defaultName = vm.packDefaultName(),
                count = sel.size,
                bytes = Format.size(ctx, sel.sumOf { if (it.isDir) app.milaffat.fs.FileOps.sizeOf(File(it.path)) else it.size }),
                onDismiss = { dialog = null },
            ) { name, format, level, pw, removeOriginals -> dialog = null; vm.pack(name, format, level, pw, removeOriginals) }
        }
    }
    vm.browse?.let { b ->
        ArchiveBrowser(b, onDismiss = { b.password?.fill(' '); vm.browse = null }) { extracted -> openFile(extracted) }
    }
    val pwReq by vm.passwordRequest.collectAsStateWithLifecycle()
    pwReq?.let { r ->
        ArchivePasswordDialog(File(r.path).name, r.wrong, onDismiss = { vm.dismissPassword() }) { pw -> vm.unpack(r.path, r.toOther, pw) }
    }
}

@Composable
private fun PanelColumn(
    vm: FilesViewModel,
    panel: Int,
    rows: List<TreeItem>,
    state: PanelState,
    rowHeight: app.milaffat.data.RowHeight,
    header: Boolean,
    isActive: Boolean,
    onOpenFile: (String) -> Unit,
    modifier: Modifier,
) {
    val c = M.colors
    val ctx = LocalContext.current
    Column(modifier.fillMaxHeight()) {
        if (header) {
            Row(
                Modifier
                    .fillMaxWidth()
                    .background(if (isActive) c.card else c.background)
                    .drawBehind {
                        if (isActive) drawRect(c.gold, size = size.copy(height = 3.dp.toPx()))
                        drawLine(c.line, Offset(0f, size.height), Offset(size.width, size.height), 1.dp.toPx())
                    }
                    .clickable { vm.setActive(panel) }
                    .padding(horizontal = 14.dp, vertical = 10.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Text(
                    stringResource(if (panel == 0) R.string.left_panel else R.string.right_panel).uppercase(),
                    style = LabelCaps, color = c.gold, modifier = Modifier.weight(1f),
                )
                if (state.selection.isNotEmpty()) {
                    val bytes = state.selection.mapNotNull { vm.entryFor(it) }.filter { !it.isDir }.sumOf { it.size }
                    Text(
                        stringResource(R.string.selected_count, state.selection.size, Format.size(ctx, bytes)).uppercase(),
                        style = LabelCaps, color = c.gold,
                    )
                }
            }
        }
        // Listan kan skrollas i sidled så att långa namn och djupa mappar syns hela.
        // I vila kortas namnen i mitten (ändelsen syns); när man sveper åt sidan visas hela namnen.
        BoxWithConstraints(Modifier.fillMaxSize()) {
        val viewport = maxWidth
        val measurer = androidx.compose.ui.text.rememberTextMeasurer()
        val density = androidx.compose.ui.platform.LocalDensity.current
        val style = nameStyle(rowHeight)
        val needed = remember(rows, rowHeight, density.fontScale) {
            var w = 0.dp
            for (it in rows) {
                if (it !is EntryItem) continue
                val px = measurer.measure(it.entry.name, style, maxLines = 1, softWrap = false).size.width
                val total = rowChrome(it.depth, rowHeight) + with(density) { px.toDp() } + 4.dp
                if (total > w) w = total
            }
            w
        }
        val contentWidth = maxOf(viewport, needed)
        val hScroll = rememberScrollState()
        val scrolled by remember { derivedStateOf { hScroll.value > 0 } }
        val pinShift = { (hScroll.value - hScroll.maxValue).toFloat() }
        val listState = rememberLazyListState()
        Box(Modifier.fillMaxSize().horizontalScroll(hScroll).testTag("tree_h$panel")) {
        LazyColumn(
            Modifier.width(contentWidth).fillMaxHeight().testTag("tree$panel").alpha(if (isActive || !header) 1f else 0.85f),
            state = listState,
            contentPadding = PaddingValues(bottom = 88.dp),
        ) {
            items(rows, key = { it.key }) { item ->
                when (item) {
                    is RootItem -> RootRow(
                        item,
                        focused = state.focus == item.root.path,
                        onTap = { vm.onFolderTap(panel, item.root.path) },
                        onArrow = { vm.toggleExpand(panel, item.root.path) },
                    )
                    is EntryItem -> {
                        val e = item.entry
                        val selected = e.path in state.selection
                        EntryRow(
                            item = item,
                            rowHeight = rowHeight,
                            selected = selected,
                            focused = e.isDir && state.focus == e.path,
                            onTap = {
                                when {
                                    state.selection.isNotEmpty() && !e.isDir -> vm.toggleSelect(panel, e.path)
                                    e.isDir -> vm.onFolderTap(panel, e.path)
                                    else -> { vm.setActive(panel); onOpenFile(e.path) }
                                }
                            },
                            onLongPress = { vm.toggleSelect(panel, e.path) },
                            onArrow = { vm.toggleExpand(panel, e.path) },
                            onCheck = { vm.toggleSelect(panel, e.path) },
                            nameMaxWidth = if (scrolled) null else (viewport - rowChrome(item.depth, rowHeight)).coerceAtLeast(24.dp),
                            pinShift = pinShift,
                        )
                    }
                    is InfoItem -> InfoRow(item)
                }
            }
            item { Spacer(Modifier.height(80.dp)) }
        }
        }
        FastScrollbar(listState, rows.size, Modifier.align(Alignment.CenterEnd).fillMaxHeight(), tag = "scrollbar$panel")
        }
    }
}

/** Den andra panelen som en smal lodrät flik vid kanten, med pil för kopieringsriktningen. */
@Composable
private fun OtherPanelTab(label: String, onSwitch: () -> Unit) {
    val c = M.colors
    Column(
        Modifier
            .width(46.dp)
            .fillMaxHeight()
            .background(c.surface)
            .clickable(onClick = onSwitch)
            .padding(vertical = 10.dp),
        horizontalAlignment = Alignment.CenterHorizontally,
    ) {
        CircleButton(Icons.AutoMirrored.Outlined.ArrowBack, null, size = 36.dp, gold = true, onClick = onSwitch)
        Box(Modifier.weight(1f).fillMaxWidth().padding(vertical = 12.dp), contentAlignment = Alignment.TopCenter) {
            Text(
                label,
                fontFamily = Inter,
                fontWeight = FontWeight.Medium,
                fontSize = 14.sp,
                color = c.text,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
                modifier = Modifier.verticalText(),
            )
        }
        CircleButton(Icons.Outlined.SwapHoriz, stringResource(R.string.switch_panel), size = 36.dp, onClick = onSwitch)
    }
}

/** Roterar text 90° moturs och byter bredd/höjd så att den ligger lodrätt. */
private fun Modifier.verticalText() = this
    .layout { measurable, constraints ->
        val placeable = measurable.measure(
            Constraints(maxWidth = if (constraints.hasBoundedHeight) constraints.maxHeight else Constraints.Infinity)
        )
        layout(placeable.height, placeable.width) {
            placeable.place(
                x = -(placeable.width / 2 - placeable.height / 2),
                y = placeable.width / 2 - placeable.height / 2,
            )
        }
    }
    .rotate(-90f)

private class ToolbarActions(
    val up: () -> Unit,
    val new: () -> Unit,
    val newFolder: () -> Unit,
    val rename: () -> Unit,
    val copy: () -> Unit,
    val move: () -> Unit,
    val share: () -> Unit,
    val delete: () -> Unit,
    val pack: () -> Unit,
    val lock: () -> Unit,
    val selectAll: () -> Unit,
    val details: () -> Unit,
    val toggleHidden: () -> Unit,
    val sort: () -> Unit,
    val search: () -> Unit,
    val refresh: () -> Unit,
    val settings: () -> Unit,
    val wifi: () -> Unit,
    val network: () -> Unit,
    val tv: () -> Unit,
    val storage: () -> Unit,
    val duplicates: () -> Unit,
    val vault: () -> Unit,
    val backup: () -> Unit,
)

@Composable
private fun Toolbar(a: ToolbarActions, hasSelection: Boolean, showHidden: Boolean) {
    val c = M.colors
    Column(
        Modifier
            .width(78.dp)
            .fillMaxHeight()
            .background(c.surface)
            .testTag("toolbar")
            .verticalScroll(rememberScrollState()),
    ) {
        ToolButton(Icons.Outlined.Add, stringResource(R.string.action_new), onClick = a.new, tag = "tool_new")
        ToolButton(Icons.Outlined.ArrowUpward, stringResource(R.string.action_up), onClick = a.up)
        ToolButton(Icons.Outlined.PieChart, stringResource(R.string.st_title), onClick = a.storage)
        ToolButton(Icons.Outlined.FileCopy, stringResource(R.string.dup_title), onClick = a.duplicates)
        ToolButton(Icons.Outlined.Edit, stringResource(R.string.action_rename), enabled = hasSelection, onClick = a.rename)
        ToolButton(Icons.Outlined.ContentCopy, stringResource(R.string.action_copy), enabled = hasSelection, onClick = a.copy)
        ToolButton(Icons.AutoMirrored.Outlined.DriveFileMove, stringResource(R.string.action_move), enabled = hasSelection, onClick = a.move)
        ToolButton(Icons.Outlined.Share, stringResource(R.string.action_share), enabled = hasSelection, onClick = a.share)
        ToolButton(Icons.Outlined.Delete, stringResource(R.string.action_delete), enabled = hasSelection, onClick = a.delete)
        ToolButton(Icons.Outlined.FolderZip, stringResource(R.string.action_pack), enabled = hasSelection, onClick = a.pack)
        ToolButton(Icons.Outlined.Lock, stringResource(R.string.vault_title), onClick = a.vault)
        ToolButton(Icons.Outlined.Backup, stringResource(R.string.bk_short), onClick = a.backup)
        ToolButton(Icons.Outlined.Info, stringResource(R.string.action_details), enabled = hasSelection, onClick = a.details)
        ToolButton(Icons.Outlined.SelectAll, stringResource(R.string.action_select_all), onClick = a.selectAll)
        ToolButton(
            if (showHidden) Icons.Outlined.VisibilityOff else Icons.Outlined.Visibility,
            stringResource(if (showHidden) R.string.action_hide_hidden else R.string.action_show_hidden),
            onClick = a.toggleHidden,
        )
        ToolButton(Icons.AutoMirrored.Outlined.Sort, stringResource(R.string.action_sort), onClick = a.sort)
        ToolButton(Icons.Outlined.ConnectedTv, stringResource(R.string.tv_short), onClick = a.tv)
        ToolButton(Icons.Outlined.Cloud, stringResource(R.string.net_short), onClick = a.network)
        ToolButton(Icons.Outlined.Wifi, stringResource(R.string.wifi_server), onClick = a.wifi)
        ToolButton(Icons.Outlined.Search, stringResource(R.string.action_search), onClick = a.search)
        ToolButton(Icons.Outlined.Refresh, stringResource(R.string.action_refresh), onClick = a.refresh)
    }
}

@Composable
private fun ToolButton(icon: ImageVector, label: String, enabled: Boolean = true, tag: String = "", onClick: () -> Unit) {
    val c = M.colors
    Column(
        Modifier
            .fillMaxWidth()
            .then(if (tag.isNotEmpty()) Modifier.testTag(tag) else Modifier)
            .clickable(enabled = enabled, onClick = onClick)
            .drawBehind { drawLine(c.line, Offset(0f, size.height), Offset(size.width, size.height), 1.dp.toPx()) }
            .padding(vertical = 9.dp, horizontal = 2.dp)
            .alpha(if (enabled) 1f else 0.4f),
        horizontalAlignment = Alignment.CenterHorizontally,
    ) {
        Icon(icon, null, tint = c.gold, modifier = Modifier.size(24.dp))
        Spacer(Modifier.height(3.dp))
        Text(label, fontFamily = Inter, fontSize = 11.sp, color = c.text, textAlign = TextAlign.Center, maxLines = 2, lineHeight = 13.sp)
    }
}

@Composable
private fun SelectionBar(count: Int, oneFolder: Boolean, bytes: Long, actions: ToolbarActions, onClear: () -> Unit) {
    val c = M.colors
    val ctx = LocalContext.current
    Column(
        Modifier
            .fillMaxWidth()
            .background(c.card)
            .drawBehind { drawRect(c.gold, size = size.copy(height = 3.dp.toPx())) },
    ) {
        Row(
            Modifier.fillMaxWidth().padding(start = 16.dp, end = 4.dp, top = 6.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Text(
                stringResource(R.string.selected_count, count, Format.size(ctx, bytes)).uppercase(),
                style = LabelCaps, color = c.gold, modifier = Modifier.weight(1f),
            )
            IconButton(onClick = onClear) { Icon(Icons.Outlined.Close, stringResource(R.string.action_clear_selection), tint = c.textMuted) }
        }
        Row(Modifier.fillMaxWidth().padding(bottom = 6.dp), horizontalArrangement = Arrangement.SpaceEvenly) {
            if (oneFolder) BarButton(Icons.Outlined.CreateNewFolder, stringResource(R.string.new_folder), actions.newFolder, "bar_new_folder")
            BarButton(Icons.Outlined.ContentCopy, stringResource(R.string.action_copy), actions.copy)
            BarButton(Icons.AutoMirrored.Outlined.DriveFileMove, stringResource(R.string.action_move), actions.move)
            BarButton(Icons.Outlined.Share, stringResource(R.string.action_share), actions.share)
            BarButton(Icons.Outlined.Lock, stringResource(R.string.action_lock), actions.lock, "bar_lock")
            BarButton(Icons.Outlined.Edit, stringResource(R.string.action_rename), actions.rename)
            BarButton(Icons.Outlined.Delete, stringResource(R.string.action_delete), actions.delete)
        }
    }
}

@Composable
private fun BarButton(icon: ImageVector, label: String, onClick: () -> Unit, tag: String = "") {
    val c = M.colors
    Column(
        Modifier.clickable(onClick = onClick).then(if (tag.isNotEmpty()) Modifier.testTag(tag) else Modifier).padding(horizontal = 4.dp, vertical = 4.dp),
        horizontalAlignment = Alignment.CenterHorizontally,
    ) {
        Icon(icon, null, tint = c.gold, modifier = Modifier.size(22.dp))
        Text(label, fontFamily = Inter, fontSize = 12.sp, color = c.text, maxLines = 1)
    }
}

@Composable
private fun SearchPanel(vm: FilesViewModel, modifier: Modifier, onClose: () -> Unit, onPick: (String) -> Unit) {
    val c = M.colors
    val ctx = LocalContext.current
    val s by vm.search.collectAsStateWithLifecycle()
    var query by rememberSaveable { mutableStateOf(s.query) }
    val folder = remember { vm.searchBase() }
    val storage = remember { vm.storageRoot() }
    var everywhere by rememberSaveable { mutableStateOf(false) }
    val base = if (everywhere) storage ?: folder else folder
    LaunchedEffect(query, everywhere) {
        delay(300)
        vm.runSearch(query, base)
    }
    Column(modifier.fillMaxHeight().padding(horizontal = 12.dp)) {
        OutlinedTextField(
            value = query,
            onValueChange = { query = it },
            singleLine = true,
            leadingIcon = { Icon(Icons.Outlined.Search, null, tint = c.gold) },
            trailingIcon = {
                IconButton(onClick = onClose, modifier = Modifier.testTag("search_close")) {
                    Icon(Icons.Outlined.Close, stringResource(R.string.search_close), tint = c.textMuted)
                }
            },
            placeholder = { Text(stringResource(R.string.search_hint, base?.let { File(it).name } ?: "")) },
            modifier = Modifier.fillMaxWidth().padding(vertical = 8.dp).testTag("search_field"),
        )
        // Var sökningen görs: mappen som är öppen eller hela lagringen
        if (storage != null && folder != null && storage != folder) {
            Row(Modifier.padding(bottom = 8.dp), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                listOf(false to File(folder).name, true to stringResource(R.string.search_everywhere)).forEach { (all, label) ->
                    val sel = everywhere == all
                    Box(
                        Modifier.clip(RoundedCornerShape(16.dp)).background(if (sel) c.selection else c.background)
                            .border(1.dp, if (sel) c.gold else c.line, RoundedCornerShape(16.dp))
                            .clickable { everywhere = all }.padding(horizontal = 12.dp, vertical = 6.dp)
                            .testTag(if (all) "search_all" else "search_here"),
                    ) { Text(label, fontFamily = Inter, fontSize = 13.sp, color = c.text, maxLines = 1, overflow = TextOverflow.Ellipsis) }
                }
            }
        }
        Text(stringResource(R.string.search_tip), fontFamily = Inter, fontSize = 12.sp, color = c.textMuted, modifier = Modifier.padding(bottom = 6.dp))
        when {
            s.running -> Text(stringResource(R.string.searching), color = c.textMuted, fontFamily = Inter)
            s.results?.isEmpty() == true -> Text(stringResource(R.string.search_none), color = c.textMuted, fontFamily = Inter)
            s.results != null -> Text(stringResource(R.string.search_results, s.results!!.size).uppercase(), style = LabelCaps, color = c.gold)
        }
        val resultList = rememberLazyListState()
        Box(Modifier.fillMaxSize()) {
        LazyColumn(Modifier.fillMaxSize(), state = resultList) {
            items(s.results.orEmpty(), key = { it.path }) { e ->
                Row(
                    Modifier.fillMaxWidth().clickable { onPick(e.path) }.padding(vertical = 8.dp),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    if (e.isDir) FolderGlyph(24.dp) else FileBadge(e.extension, 24.dp)
                    Spacer(Modifier.width(10.dp))
                    Column(Modifier.weight(1f)) {
                        app.milaffat.ui.components.MiddleText(e.name, androidx.compose.ui.text.TextStyle(fontFamily = Inter, fontSize = 15.sp), c.text)
                        Text(
                            (base?.let { b -> e.file.parent?.removePrefix(b)?.trimStart('/') } ?: "").ifEmpty { "/" } +
                                if (e.isDir) "" else " · " + Format.size(ctx, e.size),
                            fontFamily = Inter, fontSize = 12.sp, color = c.textMuted, maxLines = 1, overflow = TextOverflow.Ellipsis,
                        )
                    }
                }
                HorizontalDivider(color = c.line)
            }
        }
        FastScrollbar(resultList, modifier = Modifier.align(Alignment.CenterEnd).fillMaxHeight(), tag = "search_scrollbar")
        }
    }
}

@Composable
private fun UpdateBanner(onOpen: () -> Unit) {
    val c = M.colors
    val st by app.milaffat.update.UpdateCenter.state.collectAsStateWithLifecycle()
    val r = st.available ?: return
    Row(
        Modifier.fillMaxWidth().background(c.selection).clickable(onClick = onOpen).padding(horizontal = 16.dp, vertical = 10.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Icon(Icons.Outlined.Sync, null, tint = c.gold)
        Spacer(Modifier.width(10.dp))
        Text(stringResource(R.string.update_banner, r.version), fontFamily = Inter, fontWeight = FontWeight.Medium, color = c.text, modifier = Modifier.weight(1f))
        Text(stringResource(R.string.update_button).uppercase(), style = LabelCaps, color = c.gold)
        IconButton(onClick = { app.milaffat.update.UpdateCenter.dismiss() }) { Icon(Icons.Outlined.Close, null, tint = c.textMuted) }
    }
}
