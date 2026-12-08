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

    /**
     * Hur ett filnamn jämförs med sökningen, utan hänsyn till stora/små bokstäver:
     * med * eller ? som jokertecken (t.ex. "*.docx", "rapport?.pdf") ska hela namnet passa;
     * annars ska namnet innehålla varje ord (t.ex. "docx" eller "semester 2025").
     */
    fun nameMatcher(query: String): (String) -> Boolean {
        // Citattecken (även mobilens “ ” och ‘ ’) håller ihop en fras med mellanslag: "min rapport"
        val q = query.trim().lowercase()
            .replace('\u201C', '"').replace('\u201D', '"').replace('\u201E', '"')
            .replace('\u2018', '\'').replace('\u2019', '\'')
        val tokens = Regex("\"([^\"]*)\"?|'([^']*)'|(\\S+)").findAll(q)
            .map { m -> m.groupValues[1].ifEmpty { m.groupValues[2] }.ifEmpty { m.groupValues[3] } }
            .map { it.trim('"') }
            .filter { it.isNotEmpty() }
            .toList()
        if (tokens.isEmpty()) return { false }
        fun glob(t: String) = Regex(
            t.map { ch -> when (ch) { '*' -> ".*"; '?' -> "."; else -> Regex.escape(ch.toString()) } }.joinToString(""),
            RegexOption.IGNORE_CASE,
        )
        val patterns = tokens.filter { '*' in it || '?' in it }.map { glob(it) }
        val words = tokens.filter { '*' !in it && '?' !in it }
        return { name ->
            val n = name.lowercase()
            (patterns.isEmpty() || patterns.any { it.matches(name) }) && words.all { n.contains(it) }
        }
    }

    suspend fun search(root: File, query: String, showHidden: Boolean, limit: Int = 500): List<FsEntry> {
        val match = nameMatcher(query)
        val out = ArrayList<FsEntry>()
        val walk = root.walkTopDown().onEnter { showHidden || !it.name.startsWith(".") || it == root }
        for (f in walk) {
            currentCoroutineContext().ensureActive()
            if (f == root) continue
            if (!showHidden && f.name.startsWith(".")) continue
            if (match(f.name)) {
                out.add(toEntry(f))
                if (out.size >= limit) break
            }
        }
        return out
    }
}

/** ZIP: packa och packa upp med Javas inbyggda stöd. */
object Zip {
    suspend fun pack(
        sources: List<File>,
        dest: File,
        onProgress: (name: String, done: Long, total: Long) -> Unit,
    ) {
        val total = sources.sumOf { FileOps.sizeOf(it) }
        var done = 0L
        java.util.zip.ZipOutputStream(dest.outputStream().buffered()).use { zos ->
            suspend fun add(f: File, entryName: String) {
                currentCoroutineContext().ensureActive()
                if (f.isDirectory) {
                    zos.putNextEntry(java.util.zip.ZipEntry("$entryName/").apply { time = f.lastModified() })
                    zos.closeEntry()
                    f.listFiles()?.forEach { add(it, "$entryName/${it.name}") }
                } else {
                    zos.putNextEntry(java.util.zip.ZipEntry(entryName).apply { time = f.lastModified() })
                    f.inputStream().use { input ->
                        val buf = ByteArray(128 * 1024)
                        while (true) {
                            currentCoroutineContext().ensureActive()
                            val n = input.read(buf)
                            if (n < 0) break
                            zos.write(buf, 0, n)
                            done += n
                            onProgress(f.name, done, total)
                        }
                    }
                    zos.closeEntry()
                }
            }
            for (s in sources) add(s, s.name)
        }
    }

    /** Packar upp till en ny mapp med arkivets namn i [targetDir]. Returnerar mappen. */
    suspend fun unpack(
        zip: File,
        targetDir: File,
        onProgress: (name: String, done: Long, total: Long) -> Unit,
    ): File {
        val out = FileOps.uniqueTarget(targetDir, zip.nameWithoutExtension)
        if (!out.mkdirs()) throw IOException("mkdir ${out.name}")
        val canonicalOut = out.canonicalPath + File.separator
        val zf = try {
            java.util.zip.ZipFile(zip, Charsets.UTF_8)
        } catch (e: Exception) {
            java.util.zip.ZipFile(zip, java.nio.charset.Charset.forName("IBM437"))
        }
        zf.use { z ->
            val entries = z.entries().toList()
            val total = entries.sumOf { it.size.coerceAtLeast(0) }
            var done = 0L
            for (e in entries) {
                currentCoroutineContext().ensureActive()
                val f = File(out, e.name)
                // Skydd mot "zip slip": inget får hamna utanför målmappen
                val cp = f.canonicalPath
                if (cp != out.canonicalPath && !cp.startsWith(canonicalOut)) {
                    throw IOException("Ogiltig sökväg i arkivet: ${e.name}")
                }
                if (e.isDirectory) {
                    f.mkdirs()
                    continue
                }
                f.parentFile?.mkdirs()
                z.getInputStream(e).use { input ->
                    f.outputStream().use { output ->
                        val buf = ByteArray(128 * 1024)
                        while (true) {
                            currentCoroutineContext().ensureActive()
                            val n = input.read(buf)
                            if (n < 0) break
                            output.write(buf, 0, n)
                            done += n
                            onProgress(f.name, done, total)
                        }
                    }
                }
                if (e.time > 0) f.setLastModified(e.time)
            }
        }
        return out
    }
}
