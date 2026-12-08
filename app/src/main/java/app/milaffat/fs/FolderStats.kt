package app.milaffat.fs

import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.ensureActive
import java.io.File

/** Räknar filer, mappar och storlek, både direkt i en mapp och i alla undermappar. */
data class FolderStats(
    val files: Int = 0,
    val folders: Int = 0,
    val bytes: Long = 0,
    /** Direkt i mappen (inte undermappar). */
    val directFiles: Int = 0,
    val directFolders: Int = 0,
    /** Varje undermapp direkt under, med allt den innehåller. Störst först. */
    val perFolder: List<Pair<String, FolderStats>> = emptyList(),
) {
    operator fun plus(o: FolderStats) = FolderStats(files + o.files, folders + o.folders, bytes + o.bytes)

    companion object {
        /** Allt inuti [dir], rekursivt. Länkar följs inte. */
        suspend fun of(dir: File, perFolder: Boolean = true): FolderStats {
            var files = 0
            var folders = 0
            var bytes = 0L
            for (f in dir.walkTopDown().onEnter { it == dir || !java.nio.file.Files.isSymbolicLink(it.toPath()) }) {
                currentCoroutineContext().ensureActive()
                if (f == dir) continue
                if (f.isDirectory) folders++ else { files++; bytes += f.length() }
            }
            val children = dir.listFiles().orEmpty()
            val subs = if (perFolder) {
                children.filter { it.isDirectory }.map { it.name to of(it, perFolder = false) }
                    .sortedWith(compareByDescending<Pair<String, FolderStats>> { it.second.bytes }.thenByDescending { it.second.files })
            } else emptyList()
            return FolderStats(
                files, folders, bytes,
                directFiles = children.count { !it.isDirectory },
                directFolders = children.count { it.isDirectory },
                perFolder = subs,
            )
        }

        /** Summan för flera markerade filer och mappar. Mapparna räknas med sitt innehåll. */
        suspend fun ofSelection(items: List<File>): FolderStats {
            var sum = FolderStats()
            for (f in items) {
                sum += if (f.isDirectory) of(f, perFolder = false).let { it.copy(folders = it.folders + 1) } else FolderStats(files = 1, bytes = f.length())
            }
            return sum
        }
    }
}
