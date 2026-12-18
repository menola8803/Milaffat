package app.milaffat.ui.files

import androidx.compose.runtime.getValue
import androidx.compose.runtime.setValue
import android.app.Application
import androidx.annotation.StringRes
import androidx.lifecycle.AndroidViewModel
import androidx.lifecycle.viewModelScope
import app.milaffat.R
import app.milaffat.data.AppSettings
import app.milaffat.data.Settings
import app.milaffat.fs.FileOps
import app.milaffat.fs.FsEntry
import app.milaffat.fs.Storage
import app.milaffat.fs.StorageRoot
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.flow.MutableSharedFlow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asSharedFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.drop
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.io.File

data class PanelState(
    val expanded: Set<String> = emptySet(),
    val focus: String? = null,
    val selection: Set<String> = emptySet(),
)

sealed interface TreeItem {
    val key: String
    val depth: Int
}

data class RootItem(val root: StorageRoot, val expanded: Boolean) : TreeItem {
    override val key get() = "r:" + root.path
    override val depth get() = 0
}

data class EntryItem(val entry: FsEntry, override val depth: Int, val expanded: Boolean) : TreeItem {
    override val key get() = entry.path
}

data class InfoItem(val parent: String, override val depth: Int, val loading: Boolean) : TreeItem {
    override val key get() = "i:$parent"
}

data class Crumb(val label: String, val path: String)

data class OpProgress(@StringRes val title: Int, val name: String, val fraction: Float)

data class UiMessage(@StringRes val res: Int, val args: List<Any> = emptyList(), val haptic: Boolean = false)

data class SearchState(
    val query: String = "",
    val base: String? = null,
    val running: Boolean = false,
    val results: List<FsEntry>? = null,
)

class FilesViewModel(app: Application) : AndroidViewModel(app) {

    private val settings: StateFlow<AppSettings> = Settings.state

    private val _roots = MutableStateFlow<List<StorageRoot>>(emptyList())
    val roots: StateFlow<List<StorageRoot>> = _roots.asStateFlow()

    private val children = MutableStateFlow<Map<String, List<FsEntry>>>(emptyMap())
    private val loading = MutableStateFlow<Set<String>>(emptySet())

    private val _panels = MutableStateFlow(listOf(PanelState(), PanelState()))
    val panels: StateFlow<List<PanelState>> = _panels.asStateFlow()

    private val _active = MutableStateFlow(0)
    val active: StateFlow<Int> = _active.asStateFlow()

    private val _progress = MutableStateFlow<OpProgress?>(null)
    val progress: StateFlow<OpProgress?> = _progress.asStateFlow()

    private val _messages = MutableSharedFlow<UiMessage>(extraBufferCapacity = 8)
    val messages = _messages.asSharedFlow()

    private val _search = MutableStateFlow(SearchState())
    val search: StateFlow<SearchState> = _search.asStateFlow()

    private var opJob: Job? = null
    private var searchJob: Job? = null
    private var started = false

    val trees: StateFlow<List<List<TreeItem>>> =
        combine(_roots, children, loading, _panels) { roots, kids, load, panels ->
            panels.map { buildTree(roots, kids, load, it) }
        }.stateIn(viewModelScope, SharingStarted.Eagerly, listOf(emptyList(), emptyList()))

    init {
        viewModelScope.launch {
            settings.map { Triple(it.showHidden, it.sortBy to it.sortReverse, it.foldersFirst) }
                .distinctUntilChanged()
                .drop(1)
                .collect { reloadAll() }
        }
    }

    /** Anropas när appen har fått tillgång till lagringen. */
    fun start() {
        if (started) {
            refreshRoots()
            reloadAll()
            return
        }
        started = true
        viewModelScope.launch {
            val roots = withContext(Dispatchers.IO) { Storage.roots(getApplication()) }
            _roots.value = roots
            if (roots.isEmpty()) return@launch
            val s = settings.value
            val defaults = listOf(roots[0].path, (roots.getOrNull(1) ?: roots[0]).path)
            for (i in 0..1) {
                val saved = if (s.rememberLocation) (if (i == 0) s.lastFocus0 else s.lastFocus1) else null
                val target = saved?.takeIf { File(it).isDirectory && rootOf(it) != null } ?: defaults[i]
                reveal(i, target, select = false)
            }
        }
    }

    private fun refreshRoots() {
        viewModelScope.launch {
            _roots.value = withContext(Dispatchers.IO) { Storage.roots(getApplication()) }
        }
    }

    // ---------- Träd ----------

    private fun buildTree(
        roots: List<StorageRoot>,
        kids: Map<String, List<FsEntry>>,
        load: Set<String>,
        p: PanelState,
    ): List<TreeItem> {
        val out = ArrayList<TreeItem>()
        fun addChildren(path: String, depth: Int) {
            val list = kids[path]
            if (list == null) {
                out += InfoItem(path, depth, loading = true)
                return
            }
            if (list.isEmpty()) {
                out += InfoItem(path, depth, loading = false)
                return
            }
            for (e in list) {
                val exp = e.isDir && e.path in p.expanded
                out += EntryItem(e, depth, exp)
                if (exp) addChildren(e.path, depth + 1)
            }
        }
        for (r in roots) {
            val exp = r.path in p.expanded
            out += RootItem(r, exp)
            if (exp) addChildren(r.path, 1)
        }
        return out
    }

    private fun load(path: String) {
        if (path in loading.value) return
        loading.update { it + path }
        viewModelScope.launch {
            val list = withContext(Dispatchers.IO) { FileOps.list(path, settings.value) }
            children.update { it + (path to list) }
            loading.update { it - path }
        }
    }

    fun reloadAll() {
        val paths = children.value.keys.toList()
        viewModelScope.launch {
            val s = settings.value
            val fresh = withContext(Dispatchers.IO) {
                paths.filter { File(it).isDirectory }.associateWith { FileOps.list(it, s) }
            }
            children.value = fresh
            // Ta bort sådant som inte längre finns
            _panels.update { list ->
                list.map { p ->
                    p.copy(
                        expanded = p.expanded.filter { File(it).isDirectory }.toSet(),
                        focus = p.focus?.takeIf { File(it).isDirectory } ?: p.focus?.let { nearestExisting(it) },
                        selection = p.selection.filter { File(it).exists() }.toSet(),
                    )
                }
            }
            _panels.value.forEach { p -> p.expanded.forEach { if (it !in children.value) load(it) } }
        }
        refreshRoots()
    }

    private fun nearestExisting(path: String): String? {
        var f: File? = File(path)
        while (f != null && !f.isDirectory) f = f.parentFile
        return f?.absolutePath?.takeIf { rootOf(it) != null }
    }

    fun rootOf(path: String): StorageRoot? =
        _roots.value.filter { path == it.path || path.startsWith(it.path + "/") }.maxByOrNull { it.path.length }

    private fun updatePanel(i: Int, f: (PanelState) -> PanelState) {
        _panels.update { list -> list.mapIndexed { idx, p -> if (idx == i) f(p) else p } }
        rememberFocus()
    }

    private fun rememberFocus() {
        val s = settings.value
        if (!s.rememberLocation) return
        val p = _panels.value
        if (s.lastFocus0 != p[0].focus || s.lastFocus1 != p[1].focus) {
            Settings.update { it.copy(lastFocus0 = p[0].focus, lastFocus1 = p[1].focus) }
        }
    }

    fun setActive(i: Int) {
        _active.value = i
    }

    fun switchPanel() {
        _active.value = 1 - _active.value
    }

    /** Tryck på en mapprad: fokusera och fäll ut. Tryck igen på fokuserad mapp fäller ihop. */
    fun onFolderTap(panel: Int, path: String) {
        _active.value = panel
        val p = _panels.value[panel]
        if (p.focus == path && path in p.expanded) {
            collapse(panel, path)
        } else {
            updatePanel(panel) { it.copy(expanded = it.expanded + path, focus = path) }
            load(path)
        }
    }

    fun toggleExpand(panel: Int, path: String) {
        _active.value = panel
        val p = _panels.value[panel]
        if (path in p.expanded) collapse(panel, path) else {
            updatePanel(panel) { it.copy(expanded = it.expanded + path) }
            load(path)
        }
    }

    private fun collapse(panel: Int, path: String) {
        updatePanel(panel) { p ->
            val focusInside = p.focus != null && (p.focus == path || p.focus.startsWith("$path/"))
            p.copy(
                expanded = p.expanded.filterNot { it == path || it.startsWith("$path/") }.toSet(),
                focus = if (focusInside) path else p.focus,
            )
        }
    }

    /** Kort namn på en plats, t.ex. "Intern lagring › Download › Alif". */
    fun placeLabel(path: String): String {
        val root = rootOf(path) ?: return path
        val rel = path.removePrefix(root.path).trim('/').split('/').filter { it.isNotEmpty() }
        return (listOf(root.label) + rel).joinToString(" › ")
    }

    fun focus(panel: Int, path: String) {
        _active.value = panel
        updatePanel(panel) { it.copy(focus = path, expanded = it.expanded + path) }
        load(path)
    }

    /** Fäller ut alla mappar ner till [path] och fokuserar den (eller dess mapp om det är en fil). */
    fun reveal(panel: Int, path: String, select: Boolean = true) {
        val root = rootOf(path) ?: return
        val f = File(path)
        val dir = if (f.isDirectory) f else f.parentFile ?: return
        val chain = ArrayList<String>()
        var cur: File? = dir
        while (cur != null) {
            chain.add(cur.absolutePath)
            if (cur.absolutePath == root.path) break
            cur = cur.parentFile
        }
        updatePanel(panel) { p ->
            p.copy(
                expanded = p.expanded + chain,
                focus = dir.absolutePath,
                selection = if (select && !f.isDirectory) setOf(f.absolutePath) else p.selection,
            )
        }
        chain.forEach { load(it) }
    }

    /** Upp: gå till föräldermappen och fäll ihop den nuvarande. */
    fun up(panel: Int = _active.value): Boolean {
        val p = _panels.value[panel]
        val focus = p.focus ?: return false
        val root = rootOf(focus)
        if (root == null || focus == root.path) {
            updatePanel(panel) { it.copy(focus = null, expanded = it.expanded - focus) }
            return true
        }
        val parent = File(focus).parent ?: return false
        updatePanel(panel) { s ->
            s.copy(
                expanded = s.expanded.filterNot { it == focus || it.startsWith("$focus/") }.toSet(),
                focus = parent,
            )
        }
        return true
    }

    fun crumbs(panel: Int): List<Crumb> {
        val focus = _panels.value.getOrNull(panel)?.focus ?: return emptyList()
        val root = rootOf(focus) ?: return emptyList()
        val out = arrayListOf(Crumb(root.label, root.path))
        val rel = focus.removePrefix(root.path).trim('/')
        if (rel.isNotEmpty()) {
            var acc = root.path
            for (seg in rel.split('/')) {
                acc = "$acc/$seg"
                out += Crumb(seg, acc)
            }
        }
        return out
    }

    // ---------- Markering ----------

    fun toggleSelect(panel: Int, path: String) {
        _active.value = panel
        updatePanel(panel) { p ->
            p.copy(selection = if (path in p.selection) p.selection - path else p.selection + path)
        }
    }

    fun clearSelection(panel: Int = _active.value) {
        updatePanel(panel) { it.copy(selection = emptySet()) }
    }

    fun selectAll(panel: Int = _active.value) {
        val focus = _panels.value[panel].focus ?: run { msg(R.string.select_folder_first); return }
        val list = children.value[focus].orEmpty()
        updatePanel(panel) { it.copy(selection = list.map { e -> e.path }.toSet()) }
    }

    fun entryFor(path: String): FsEntry? {
        val parent = File(path).parent ?: return null
        return children.value[parent]?.firstOrNull { it.path == path }
    }

    fun selectedEntries(panel: Int = _active.value): List<FsEntry> =
        _panels.value[panel].selection.map { entryFor(it) ?: FileOps.toEntry(File(it)) }

    // ---------- Filåtgärder ----------

    private fun msg(@StringRes res: Int, vararg args: Any, haptic: Boolean = false) {
        _messages.tryEmit(UiMessage(res, args.toList(), haptic))
    }

    /** Kontrollerar kopiera/flytta och returnerar målmappen, eller null med ett meddelande. */
    fun transferTarget(): String? {
        val a = _active.value
        val src = _panels.value[a]
        if (src.selection.isEmpty()) { msg(R.string.select_first); return null }
        val target = _panels.value[1 - a].focus
        if (target == null) { msg(R.string.no_target); return null }
        if (src.selection.all { File(it).parent == target }) { msg(R.string.same_folder); return null }
        return target
    }

    fun transfer(move: Boolean) {
        val a = _active.value
        val target = transferTarget() ?: return
        val sources = _panels.value[a].selection.map { File(it) }
        runOp(if (move) R.string.moving else R.string.copying) {
            val n = FileOps.transfer(sources, File(target), move) { name, done, total ->
                _progress.value = OpProgress(
                    if (move) R.string.moving else R.string.copying,
                    name,
                    if (total > 0) (done.toFloat() / total).coerceIn(0f, 1f) else 0f,
                )
            }
            clearSelection(a)
            msg(if (move) R.string.done_move else R.string.done_copy, n, haptic = true)
        }
    }

    fun delete() {
        val a = _active.value
        val sources = _panels.value[a].selection.map { File(it) }
        if (sources.isEmpty()) { msg(R.string.select_first); return }
        runOp(R.string.deleting) {
            var n = 0
            for (f in sources) {
                _progress.value = OpProgress(R.string.deleting, f.name, n.toFloat() / sources.size)
                FileOps.deleteRecursive(f)
                n++
            }
            clearSelection(a)
            msg(R.string.done_delete, n, haptic = true)
        }
    }

    /** Förslag på namn för ett nytt arkiv av markeringen. */
    fun packDefaultName(): String {
        val sel = _panels.value[_active.value].selection.map { File(it) }
        val dir = sel.firstOrNull()?.parentFile
        return if (sel.size == 1) sel.first().nameWithoutExtension.ifEmpty { sel.first().name } else dir?.name ?: "arkiv"
    }

    /** Packar markerade filer till ett arkiv i samma mapp. */
    fun pack(
        name: String = packDefaultName(),
        format: app.milaffat.fs.ArchiveFormat = app.milaffat.fs.ArchiveFormat.ZIP,
        level: Int = 5,
        password: CharArray? = null,
        /** Ta bort originalen när arkivet är klart (för Lås: bara den krypterade filen blir kvar). */
        removeOriginals: Boolean = false,
    ) {
        val a = _active.value
        val sel = _panels.value[a].selection.map { File(it) }
        if (sel.isEmpty()) { msg(R.string.select_first); return }
        val dir = sel.first().parentFile ?: return
        val base = name.trim().ifEmpty { packDefaultName() }.replace('/', '_')
        runOp(R.string.packing) {
            val dest = FileOps.uniqueTarget(dir, "$base.${format.ext}")
            try {
                app.milaffat.fs.Archives.pack(sel, dest, format, level, password?.takeIf { format.supportsPassword && it.isNotEmpty() }) { n, done, total ->
                    _progress.value = OpProgress(R.string.packing, n, if (total > 0) done.toFloat() / total else 0f)
                }
            } catch (e: Throwable) {
                dest.delete()
                throw e
            } finally {
                password?.fill(' ')
            }
            if (removeOriginals) {
                // Kontrollera arkivet innan originalen tas bort
                if (!dest.isFile || dest.length() == 0L) throw java.io.IOException("Arkivet blev tomt")
                if (format == app.milaffat.fs.ArchiveFormat.ZIP) {
                    val z = net.lingala.zip4j.ZipFile(dest)
                    val names = z.use { if (it.isValidZipFile) it.fileHeaders.map { h -> h.fileName.trimEnd('/') } else emptyList() }
                    if (sel.any { f -> names.none { it == f.name || it.startsWith(f.name + "/") } }) throw java.io.IOException("Arkivet är ofullständigt")
                }
                sel.forEach { FileOps.deleteRecursive(it) }
            }
            clearSelection(a)
            updatePanel(a) { it.copy(selection = setOf(dest.absolutePath)) }
            msg(if (removeOriginals && password != null) R.string.done_lock else R.string.done_pack, dest.name, haptic = true)
        }
    }

    /** Arkiv som väntar på lösenord. */
    data class PasswordRequest(val path: String, val toOther: Boolean, val wrong: Boolean)
    private val _passwordRequest = MutableStateFlow<PasswordRequest?>(null)
    val passwordRequest: StateFlow<PasswordRequest?> = _passwordRequest.asStateFlow()
    fun dismissPassword() { _passwordRequest.value = null }

    /** Packar upp ett arkiv, antingen bredvid det eller i andra panelens mapp. */
    /** Arkivet som visas med "Visa innehåll" (null = inget). */
    var browse by androidx.compose.runtime.mutableStateOf<ArchiveBrowse?>(null)

    fun unpack(path: String, toOther: Boolean, password: CharArray? = null) {
        val archive = File(path)
        val target = if (toOther) {
            _panels.value[1 - _active.value].focus?.let { File(it) } ?: run { msg(R.string.no_target); return }
        } else archive.parentFile ?: return
        _passwordRequest.value = null
        runOp(R.string.unpacking) {
            try {
                val out = app.milaffat.fs.Archives.unpack(archive, target, password) { n, done, total ->
                    _progress.value = OpProgress(R.string.unpacking, n, if (total > 0) done.toFloat() / total else 0f)
                }
                msg(R.string.done_unpack, out.name, haptic = true)
            } catch (e: app.milaffat.fs.PasswordNeededException) {
                _passwordRequest.value = PasswordRequest(path, toOther, e.wrong)
            } finally {
                password?.fill(' ')
            }
        }
    }

    fun rename(path: String, newName: String) {
        if (!FileOps.isValidName(newName)) { msg(R.string.invalid_name); return }
        viewModelScope.launch {
            try {
                val dst = withContext(Dispatchers.IO) { FileOps.rename(path, newName) }
                _panels.update { list ->
                    list.map { p ->
                        p.copy(
                            selection = p.selection.map { if (it == path) dst.absolutePath else it }.toSet(),
                            focus = p.focus?.let { replacePrefix(it, path, dst.absolutePath) },
                            expanded = p.expanded.map { replacePrefix(it, path, dst.absolutePath) }.toSet(),
                        )
                    }
                }
                reloadAll()
            } catch (e: FileAlreadyExistsException) {
                msg(R.string.name_exists)
            } catch (e: Exception) {
                msg(R.string.operation_failed, e.message ?: e.javaClass.simpleName)
            }
        }
    }

    private fun replacePrefix(p: String, old: String, new: String) =
        if (p == old) new else if (p.startsWith("$old/")) new + p.substring(old.length) else p

    /** Skapa en fil eller mapp i [dir]. En ny mapp öppnas direkt i trädet. */
    fun create(dir: String, name: String, folder: Boolean) {
        val panel = _active.value
        if (!FileOps.isValidName(name)) { msg(R.string.invalid_name); return }
        viewModelScope.launch {
            try {
                val f = withContext(Dispatchers.IO) {
                    if (folder) FileOps.createFolder(dir, name) else FileOps.createFile(dir, name)
                }
                reloadAll()
                if (folder) {
                    clearSelection(panel)
                    // Fäll ut alla mappar ner till den nya så att den syns
                    val top = rootOf(dir)?.path ?: dir
                    val chain = generateSequence(File(dir)) { it.parentFile }.map { it.path }
                        .takeWhile { it == top || it.startsWith("$top/") }.toList()
                    updatePanel(panel) { it.copy(expanded = it.expanded + chain) }
                    chain.forEach { load(it) }
                    focus(panel, f.absolutePath)
                }
            } catch (e: FileAlreadyExistsException) {
                msg(R.string.name_exists)
            } catch (e: Exception) {
                msg(R.string.operation_failed, e.message ?: e.javaClass.simpleName)
            }
        }
    }

    private fun runOp(@StringRes title: Int, block: suspend () -> Unit) {
        if (opJob?.isActive == true) return
        _progress.value = OpProgress(title, "", 0f)
        opJob = viewModelScope.launch {
            try {
                withContext(Dispatchers.IO) { block() }
            } catch (e: CancellationException) {
                // avbruten av användaren
            } catch (e: Exception) {
                msg(R.string.operation_failed, e.message ?: e.javaClass.simpleName)
            } finally {
                _progress.value = null
                reloadAll()
            }
        }
    }

    fun cancelOp() {
        opJob?.cancel()
    }

    // ---------- Sök ----------

    fun searchBase(): String? {
        val p = _panels.value[_active.value]
        return p.focus ?: _roots.value.firstOrNull()?.path
    }

    /** Hela lagringen (första roten), för att söka överallt. */
    fun storageRoot(): String? = _roots.value.firstOrNull()?.path

    fun runSearch(query: String, where: String? = null) {
        val base = where ?: searchBase() ?: return
        searchJob?.cancel()
        if (query.isBlank()) {
            _search.value = SearchState(query, base)
            return
        }
        _search.value = SearchState(query, base, running = true, results = _search.value.results)
        searchJob = viewModelScope.launch {
            val res = withContext(Dispatchers.IO) {
                FileOps.search(File(base), query, settings.value.showHidden)
            }
            _search.value = SearchState(query, base, running = false, results = res)
        }
    }

    fun clearSearch() {
        searchJob?.cancel()
        _search.value = SearchState()
    }
}
