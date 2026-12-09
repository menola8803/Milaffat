package app.milaffat.ui.storage

import android.app.Application
import androidx.lifecycle.AndroidViewModel
import androidx.lifecycle.viewModelScope
import app.milaffat.fs.Category
import app.milaffat.fs.DupGroup
import app.milaffat.fs.DupMode
import app.milaffat.fs.Duplicates
import app.milaffat.fs.ImageHash
import app.milaffat.fs.Storage
import app.milaffat.fs.StorageReport
import app.milaffat.fs.StorageScan
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.io.File

data class StorageUi(
    val total: Long = 0,
    val free: Long = 0,
    val report: StorageReport? = null,
    val scanned: Int = 0,
    val scanning: Boolean = false,
    /** Dubbletter efter innehåll, för rutan "Frigör". */
    val dupCount: Int = 0,
    val dupBytes: Long = 0,
)

data class DupUi(
    val mode: DupMode = DupMode.CONTENT,
    val keepNewest: Boolean = false,
    val groups: List<DupGroup> = emptyList(),
    val selected: Set<String> = emptySet(),
    val checked: Int = 0,
    val scanning: Boolean = false,
    val deleting: Boolean = false,
    val lastDeleted: Int? = null,
    /** Mappen som söks, eller null för hela lagringen. */
    val folder: String? = null,
    /** Mappen som var öppen när Dubbletter startades (visas som val). */
    val suggested: String? = null,
    /** Mappar som valts tidigare med Välj mapp (senaste först). */
    val recent: List<String> = emptyList(),
) {
    val selectedBytes: Long
        get() = groups.flatMap { it.files }.filter { it.path in selected }.sumOf { it.size }
}

class StorageViewModel(app: Application) : AndroidViewModel(app) {
    private val _ui = MutableStateFlow(StorageUi())
    val ui: StateFlow<StorageUi> = _ui
    private val _dup = MutableStateFlow(DupUi())
    val dup: StateFlow<DupUi> = _dup
    private var dupJob: Job? = null

    private fun roots(): List<File> = Storage.roots(getApplication()).map { File(it.path) }

    fun scan() {
        if (_ui.value.scanning) return
        val primary = Storage.roots(getApplication()).firstOrNull()
        _ui.update { it.copy(scanning = true, total = primary?.total ?: 0, free = primary?.free ?: 0) }
        viewModelScope.launch {
            val report = withContext(Dispatchers.IO) {
                StorageScan.scan(File(primary?.path ?: "/sdcard")) { n -> _ui.update { it.copy(scanned = n) } }
            }
            _ui.update { it.copy(report = report, scanning = false) }
            val groups = withContext(Dispatchers.IO) { Duplicates.find(roots(), DupMode.CONTENT, minSize = 1024) }
            _ui.update { it.copy(dupCount = groups.sumOf { g -> g.files.size - 1 }, dupBytes = groups.sumOf { g -> g.wasted }) }
        }
    }

    /** Startar Dubbletter för en mapp (eller hela lagringen om [folder] är null). */
    fun openFor(folder: String?) {
        val f = folder?.takeIf { p -> roots().none { it.path == p } }
        _dup.update { it.copy(folder = f, suggested = f) }
        findDuplicates()
    }

    fun setFolder(folder: String?) {
        if (_dup.value.folder == folder) return
        _dup.update { it.copy(folder = folder) }
        findDuplicates()
    }

    private val prefs get() = getApplication<android.app.Application>().getSharedPreferences("dubbletter", android.content.Context.MODE_PRIVATE)

    init {
        val saved = prefs.getString("recent", "").orEmpty().split('\n').filter { it.isNotBlank() && File(it).isDirectory }
        _dup.update { it.copy(recent = saved) }
    }

    /** Mapp vald med Välj mapp: sök där och kom ihåg den (högst fem). */
    fun pickFolder(folder: String) {
        val f = folder.takeIf { p -> roots().none { it.path == p } }
        if (f != null) {
            val recent = (listOf(f) + _dup.value.recent.filter { it != f }).take(5)
            prefs.edit().putString("recent", recent.joinToString("\n")).apply()
            _dup.update { it.copy(recent = recent) }
        }
        setFolder(f)
    }

    fun storageRoot(): String = roots().firstOrNull()?.path ?: "/sdcard"

    fun findDuplicates(mode: DupMode = _dup.value.mode) {
        dupJob?.cancel()
        _dup.update { it.copy(mode = mode, scanning = true, groups = emptyList(), selected = emptySet(), checked = 0, lastDeleted = null) }
        dupJob = viewModelScope.launch {
            val groups = withContext(Dispatchers.IO) {
                Duplicates.find(
                    _dup.value.folder?.let { listOf(File(it)) } ?: roots(), mode,
                    minSize = if (mode == DupMode.CONTENT || mode == DupMode.SIMILAR_IMAGES) 1024 else 1,
                    imageHash = { ImageHash.dHash(it) },
                ) { n -> _dup.update { it.copy(checked = n) } }
            }
            _dup.update {
                // Namn och storlek kan ge olika filer: markera bara automatiskt när innehållet är samma
                val auto = if (mode == DupMode.CONTENT) Duplicates.autoSelect(groups, it.keepNewest) else emptySet()
                it.copy(groups = groups, selected = auto, scanning = false)
            }
        }
    }

    fun setKeepNewest(newest: Boolean) = _dup.update { it.copy(keepNewest = newest, selected = Duplicates.autoSelect(it.groups, newest)) }

    fun selectAll() = _dup.update { it.copy(selected = Duplicates.autoSelect(it.groups, it.keepNewest)) }

    fun toggle(path: String) = _dup.update { s ->
        val sel = if (path in s.selected) s.selected - path else s.selected + path
        // Minst en fil i varje grupp måste vara kvar
        val g = s.groups.firstOrNull { gr -> gr.files.any { it.path == path } }
        if (g != null && g.files.all { it.path in sel }) s else s.copy(selected = sel)
    }

    fun keep(path: String) = _dup.update { s ->
        val g = s.groups.firstOrNull { gr -> gr.files.any { it.path == path } } ?: return@update s
        s.copy(selected = s.selected - path + g.files.map { it.path }.filter { it != path })
    }

    fun deleteSelected() {
        val s = _dup.value
        if (s.selected.isEmpty()) return
        _dup.update { it.copy(deleting = true) }
        viewModelScope.launch {
            val deleted = withContext(Dispatchers.IO) { s.selected.filter { File(it).delete() }.toSet() }
            _dup.update { cur ->
                val groups = cur.groups.map { g -> g.copy(files = g.files.filter { it.path !in deleted }) }.filter { it.files.size > 1 }
                cur.copy(groups = groups, selected = cur.selected - deleted, deleting = false, lastDeleted = deleted.size)
            }
            _ui.update { it.copy(report = null) }
            scan()
        }
    }

    companion object {
        val order = listOf(Category.VIDEO, Category.IMAGES, Category.APPS, Category.AUDIO, Category.DOCUMENTS, Category.ARCHIVES, Category.OTHER)
    }
}
