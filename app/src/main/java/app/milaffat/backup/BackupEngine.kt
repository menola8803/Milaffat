package app.milaffat.backup

import app.milaffat.net.RemoteFs
import app.milaffat.net.RemotePath
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.ensureActive
import java.io.File
import java.io.IOException
import java.text.SimpleDateFormat
import java.util.Calendar
import java.util.Date
import java.util.Locale

/** Vart en backup skrivs. Sökvägar är relativa och har "/" mellan delarna. */
interface BackupTarget : AutoCloseable {
    fun put(source: File, rel: String)
    fun remove(rel: String)
    /** Storlek på filen i målet, eller null om den inte finns (eller inte kan kontrolleras). */
    fun sizeOf(rel: String): Long? = null
    override fun close() {}
}

/** Mapp på telefonen eller minneskortet. Ändrade filer kan sparas som äldre versioner. */
class LocalTarget(val root: File, private val keepDays: Int = 0, private val now: () -> Long = System::currentTimeMillis) : BackupTarget {
    private val stamp by lazy { SimpleDateFormat("yyyy-MM-dd_HHmm", Locale.ROOT).format(Date(now())) }

    private fun file(rel: String): File {
        val parts = rel.split('/').filter { it.isNotEmpty() && it != "." && it != ".." }
        return parts.fold(root) { f, p -> File(f, p) }
    }

    override fun sizeOf(rel: String): Long? = file(rel).takeIf { it.isFile }?.length()

    override fun put(source: File, rel: String) {
        val dst = file(rel)
        dst.parentFile?.mkdirs()
        if (dst.exists() && keepDays > 0) keepVersion(dst, rel)
        val tmp = File(dst.parentFile, ".${dst.name}.milaffat-tmp")
        source.inputStream().use { i -> tmp.outputStream().use { o -> i.copyTo(o, 256 * 1024) } }
        if (dst.exists() && !dst.delete()) { tmp.delete(); throw IOException("Kunde inte ersätta ${dst.name}") }
        if (!tmp.renameTo(dst)) { tmp.delete(); throw IOException("Kunde inte spara ${dst.name}") }
        dst.setLastModified(source.lastModified())
    }

    override fun remove(rel: String) {
        val f = file(rel)
        if (!f.exists()) return
        if (keepDays > 0) keepVersion(f, rel) else f.delete()
        // Ta bort tomma mappar uppåt
        var p = f.parentFile
        while (p != null && p != root && p.isDirectory && (p.list()?.isEmpty() == true)) { p.delete(); p = p.parentFile }
    }

    private fun keepVersion(f: File, rel: String) {
        val v = File(File(root, VERSIONS), stamp)
        val dst = rel.split('/').filter { it.isNotEmpty() }.fold(v) { d, p -> File(d, p) }
        dst.parentFile?.mkdirs()
        if (!f.renameTo(dst)) f.delete()
    }

    /** Tar bort versioner som är äldre än [keepDays]. */
    fun pruneVersions() {
        val dir = File(root, VERSIONS)
        if (!dir.isDirectory) return
        val limit = now() - keepDays * 86_400_000L
        val fmt = SimpleDateFormat("yyyy-MM-dd_HHmm", Locale.ROOT)
        dir.listFiles()?.forEach { d ->
            val t = runCatching { fmt.parse(d.name)?.time }.getOrNull() ?: return@forEach
            if (keepDays <= 0 || t < limit) d.deleteRecursively()
        }
        if (dir.list()?.isEmpty() == true) dir.delete()
    }

    companion object { const val VERSIONS = ".versioner" }
}

/** Mapp på en server (SMB, SFTP, FTP, WebDAV). */
class RemoteTarget(private val fs: RemoteFs, private val base: String) : BackupTarget {
    private val made = HashSet<String>()

    private fun ensureDir(dir: String) {
        if (dir.isEmpty() || dir in made) return
        ensureDir(RemotePath.parent(dir))
        runCatching { fs.mkdir(dir) } // finns den redan går det också bra
        made.add(dir)
    }

    override fun put(source: File, rel: String) {
        val path = RemotePath.join(base, rel)
        ensureDir(RemotePath.parent(path))
        source.inputStream().buffered(256 * 1024).use { fs.upload(it, source.length(), path) }
    }

    override fun remove(rel: String) {
        runCatching { fs.delete(RemotePath.join(base, rel), false) }
    }

    override fun close() = fs.close()
}

data class BackupResult(
    val copied: Int = 0,
    val bytes: Long = 0,
    val removed: Int = 0,
    val failed: Int = 0,
    val error: String? = null,
)

object BackupEngine {
    /**
     * Kopierar nya och ändrade filer från [source] till [target].
     * [state] håller "storlek:ändrad" för varje fil som kopierats förut och uppdateras.
     * Med [mirror] tas filer som försvunnit ur källan bort även i målet.
     */
    suspend fun run(
        source: File,
        target: BackupTarget,
        state: MutableMap<String, String>,
        mirror: Boolean,
        skipHidden: Boolean = true,
        progress: (name: String, done: Int, total: Int) -> Unit = { _, _, _ -> },
    ): BackupResult {
        if (!source.isDirectory) return BackupResult(error = "Källmappen finns inte: ${source.path}")
        val files = source.walkTopDown()
            .onEnter { it == source || !(skipHidden && it.name.startsWith(".")) }
            .filter { it.isFile && !(skipHidden && it.name.startsWith(".")) }
            .toList()
        val seen = HashSet<String>()
        val todo = ArrayList<Pair<File, String>>()
        for (f in files) {
            val rel = f.relativeTo(source).invariantSeparatorsPath
            seen.add(rel)
            val sig = "${f.length()}:${f.lastModified()}"
            if (state[rel] == sig) continue
            // Okänd i listan men redan likadan i målet: räkna som kopierad
            if (state[rel] == null && target.sizeOf(rel) == f.length()) { state[rel] = sig; continue }
            todo.add(f to rel)
        }
        var copied = 0; var bytes = 0L; var failed = 0; var removed = 0
        var firstError: String? = null
        todo.forEachIndexed { i, (f, rel) ->
            currentCoroutineContext().ensureActive()
            progress(f.name, i, todo.size)
            try {
                target.put(f, rel)
                state[rel] = "${f.length()}:${f.lastModified()}"
                copied++; bytes += f.length()
            } catch (e: Exception) {
                failed++
                if (firstError == null) firstError = "${f.name}: ${e.message ?: e.javaClass.simpleName}"
                // Når vi inte målet alls är det ingen idé att fortsätta
                if (failed >= 3 && copied == 0) return BackupResult(copied, bytes, removed, failed, firstError)
            }
        }
        val gone = state.keys.filter { it !in seen }
        for (rel in gone) {
            if (mirror) { target.remove(rel); removed++ }
            state.remove(rel)
        }
        if (target is LocalTarget) target.pruneVersions()
        progress("", todo.size, todo.size)
        return BackupResult(copied, bytes, removed, failed, firstError)
    }
}

/** När jobb körs. */
enum class Repeat { MANUAL, DAILY, WEEKLY }

object Schedule {
    /** Nästa körning efter [now], eller null för manuella jobb. [day] är Calendar.MONDAY..SUNDAY. */
    fun next(job: BackupJob, now: Long): Long? = next(job.repeat, job.hour, job.day, now, job.minute)

    fun next(repeat: Repeat, hour: Int, day: Int, now: Long, minute: Int = 0): Long? {
        if (repeat == Repeat.MANUAL) return null
        val c = Calendar.getInstance().apply {
            timeInMillis = now
            set(Calendar.HOUR_OF_DAY, hour); set(Calendar.MINUTE, minute.coerceIn(0, 59)); set(Calendar.SECOND, 0); set(Calendar.MILLISECOND, 0)
        }
        if (repeat == Repeat.DAILY) {
            if (c.timeInMillis <= now) c.add(Calendar.DAY_OF_YEAR, 1)
            return c.timeInMillis
        }
        while (c.get(Calendar.DAY_OF_WEEK) != day || c.timeInMillis <= now) c.add(Calendar.DAY_OF_YEAR, 1)
        return c.timeInMillis
    }
}
