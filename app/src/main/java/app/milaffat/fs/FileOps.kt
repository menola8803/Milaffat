package app.milaffat.fs

import app.milaffat.data.AppSettings
import app.milaffat.data.SortBy
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.ensureActive
import java.io.File
import java.io.IOException

object FileOps {

    fun list(dir: String, settings: AppSettings): List<FsEntry> {
        val files = File(dir).listFiles() ?: return emptyList()
        val entries = files.asSequence()
            .filter { settings.showHidden || !it.name.startsWith(".") }
            .map { toEntry(it, settings.showHidden) }
            .toList()
        return sort(entries, settings)
    }

    fun toEntry(f: File, showHidden: Boolean = true): FsEntry {
        val isDir = f.isDirectory
        var folders = 0
        var filesCount = 0
        if (isDir) {
            f.listFiles()?.let { kids ->
                for (k in kids.take(2000)) {
                    if (!showHidden && k.name.startsWith(".")) continue
                    if (k.isDirectory) folders++ else filesCount++
                }
            }
        }
        return FsEntry(
            path = f.absolutePath,
            name = f.name,
            isDir = isDir,
            size = if (isDir) 0L else f.length(),
            modified = f.lastModified(),
            folderCount = folders,
            fileCount = filesCount,
        )
    }

    fun sort(entries: List<FsEntry>, s: AppSettings): List<FsEntry> {
        val byKey: Comparator<FsEntry> = when (s.sortBy) {
            SortBy.NAME -> compareBy(String.CASE_INSENSITIVE_ORDER) { it.name }
            SortBy.EXTENSION -> compareBy<FsEntry> { it.extension }
                .thenBy(String.CASE_INSENSITIVE_ORDER) { it.name }
            SortBy.SIZE -> compareBy<FsEntry> { it.size }
                .thenBy(String.CASE_INSENSITIVE_ORDER) { it.name }
            SortBy.DATE -> compareBy<FsEntry> { it.modified }
                .thenBy(String.CASE_INSENSITIVE_ORDER) { it.name }
        }
        val ordered = if (s.sortReverse) byKey.reversed() else byKey
        val c = if (s.foldersFirst) compareBy<FsEntry> { !it.isDir }.then(ordered) else ordered
        return entries.sortedWith(c)
    }

    fun isValidName(name: String): Boolean =
        name.isNotBlank() && name != "." && name != ".." && !name.contains('/') && !name.contains('\u0000')

    fun createFolder(parent: String, name: String): File {
        val f = File(parent, name)
        if (f.exists()) throw FileAlreadyExistsException(f)
        if (!f.mkdirs()) throw IOException("mkdir")
        return f
    }

    fun createFile(parent: String, name: String): File {
        val f = File(parent, name)
        if (f.exists()) throw FileAlreadyExistsException(f)
        if (!f.createNewFile()) throw IOException("create")
        return f
    }

    fun rename(path: String, newName: String): File {
        val src = File(path)
        val dst = File(src.parentFile, newName)
        if (dst.exists() && !dst.absolutePath.equals(src.absolutePath, ignoreCase = true)) {
            throw FileAlreadyExistsException(dst)
        }
        if (!src.renameTo(dst)) throw IOException("rename")
        return dst
    }

    /** Ger ett ledigt namn, t.ex. "bild (1).jpg" om "bild.jpg" redan finns. */
    fun uniqueTarget(dir: File, name: String): File {
        var f = File(dir, name)
        if (!f.exists()) return f
        val dot = name.lastIndexOf('.')
        val base = if (dot > 0) name.substring(0, dot) else name
        val ext = if (dot > 0) name.substring(dot) else ""
        var i = 1
        while (f.exists()) {
            f = File(dir, "$base ($i)$ext")
            i++
        }
        return f
    }

    fun isInside(child: File, parent: File): Boolean {
        val c = child.canonicalPath
        val p = parent.canonicalPath
        return c == p || c.startsWith("$p/")
    }

    /** Kopierar eller flyttar [sources] till [targetDir]. Returnerar antal klara objekt. */
    suspend fun transfer(
        sources: List<File>,
        targetDir: File,
        move: Boolean,
        onProgress: (name: String, bytesDone: Long, bytesTotal: Long) -> Unit,
    ): Int {
        val total = sources.sumOf { sizeOf(it) }
        var done = 0L
        var count = 0
        for (src in sources) {
            currentCoroutineContext().ensureActive()
            if (src.isDirectory && isInside(targetDir, src)) {
                throw IOException("Kan inte kopiera en mapp in i sig själv: ${src.name}")
            }
            val dst = uniqueTarget(targetDir, src.name)
            if (move && src.renameTo(dst)) {
                done += sizeOf(dst)
                onProgress(src.name, done, total)
            } else {
                copyRecursive(src, dst) { n, b ->
                    done += b
                    onProgress(n, done, total)
                }
                if (move) deleteRecursive(src)
            }
            count++
        }
        return count
    }

    private suspend fun copyRecursive(src: File, dst: File, onBytes: (String, Long) -> Unit) {
        currentCoroutineContext().ensureActive()
        if (src.isDirectory) {
            if (!dst.exists() && !dst.mkdirs()) throw IOException("mkdir ${dst.name}")
            src.listFiles()?.forEach { copyRecursive(it, File(dst, it.name), onBytes) }
        } else {
            src.inputStream().use { input ->
                dst.outputStream().use { output ->
                    val buf = ByteArray(256 * 1024)
                    while (true) {
                        currentCoroutineContext().ensureActive()
                        val n = input.read(buf)
                        if (n < 0) break
                        output.write(buf, 0, n)
                        onBytes(src.name, n.toLong())
                    }
                }
            }
            dst.setLastModified(src.lastModified())
        }
    }

    suspend fun deleteRecursive(f: File) {
        currentCoroutineContext().ensureActive()
        if (f.isDirectory) f.listFiles()?.forEach { deleteRecursive(it) }
        if (!f.delete() && f.exists()) throw IOException("delete ${f.name}")
    }

    fun sizeOf(f: File): Long =
        if (f.isDirectory) f.walkTopDown().filter { it.isFile }.sumOf { it.length() } else f.length()

    suspend fun search(root: File, query: String, showHidden: Boolean, limit: Int = 500): List<FsEntry> {
        val q = query.trim().lowercase()
        val out = ArrayList<FsEntry>()
        val walk = root.walkTopDown().onEnter { showHidden || !it.name.startsWith(".") || it == root }
        for (f in walk) {
            currentCoroutineContext().ensureActive()
            if (f == root) continue
            if (!showHidden && f.name.startsWith(".")) continue
            if (f.name.lowercase().contains(q)) {
                out.add(toEntry(f))
                if (out.size >= limit) break
            }
        }
        return out
    }
}
