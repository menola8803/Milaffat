package app.milaffat.backup

import app.milaffat.net.RemoteFs
import app.milaffat.net.RemotePath
import java.io.File
import java.io.IOException
import java.text.SimpleDateFormat
import java.util.Locale

/** En fil i en backup som går att återställa. [rel] har "/" mellan delarna. */
data class RestoreFile(
    val rel: String,
    val size: Long,
    val time: Long,
    /** Finns bara i äldre versioner (raderad i källan). */
    val deleted: Boolean = false,
    /** Tidsstämplar för äldre versioner av filen, nyast först. */
    val versions: List<String> = emptyList(),
)

/** Vad som händer när filen redan finns där den återställs. */
enum class Conflict { KEEP_BOTH, OVERWRITE, SKIP }

data class RestoreResult(val restored: Int, val skipped: Int, val failed: Int, val error: String? = null)

/** En backup att återställa från: en mapp på telefonen eller en disk (med versioner), eller en server. */
interface RestoreSource : AutoCloseable {
    /** Äldre versioner (tidsstämplar), nyast först. Tom för nätverk. */
    val stamps: List<String>
    /** Alla filer som de såg ut vid [stamp] (null = senaste backupen). */
    fun snapshot(stamp: String?): List<RestoreFile>
    /** Kopiera filen [rel] (vid [version], null = senaste) till [to]. */
    fun copy(rel: String, version: String?, to: File)
    override fun close() {}
}

object RestoreFmt {
    private val fmt get() = SimpleDateFormat("yyyy-MM-dd_HHmm", Locale.ROOT)
    fun time(stamp: String): Long = runCatching { fmt.parse(stamp)?.time }.getOrNull() ?: 0L
    fun stamp(time: Long): String = fmt.format(java.util.Date(time))
}

/** Backup i en mapp. Ändrade och raderade filer ligger i ".versioner/<tid>/...". */
class LocalRestore(private val root: File) : RestoreSource {
    private val versionsDir = File(root, LocalTarget.VERSIONS)

    override val stamps: List<String> =
        versionsDir.listFiles()?.filter { it.isDirectory && RestoreFmt.time(it.name) > 0 }?.map { it.name }?.sortedDescending().orEmpty()

    private fun walk(dir: File): Map<String, File> {
        if (!dir.isDirectory) return emptyMap()
        return dir.walkTopDown()
            .onEnter { it == dir || (it.name != LocalTarget.VERSIONS && !it.name.startsWith(".")) }
            .filter { it.isFile && !it.name.startsWith(".") }
            .associateBy { it.relativeTo(dir).invariantSeparatorsPath }
    }

    private val current by lazy { walk(root) }
    private val byStamp by lazy { stamps.associateWith { walk(File(versionsDir, it)) } }

    private fun versionsOf(rel: String) = stamps.filter { byStamp[it]?.containsKey(rel) == true }

    override fun snapshot(stamp: String?): List<RestoreFile> {
        val all = (current.keys + byStamp.values.flatMap { it.keys }).toSortedSet()
        return all.mapNotNull { rel ->
            val versions = versionsOf(rel)
            if (stamp == null) {
                current[rel]?.let { return@mapNotNull RestoreFile(rel, it.length(), it.lastModified(), versions = versions) }
                val newest = versions.first()
                val f = byStamp.getValue(newest).getValue(rel)
                RestoreFile(rel, f.length(), f.lastModified(), deleted = true, versions = versions)
            } else {
                val at = RestoreFmt.time(stamp)
                // Den äldsta versionen som sparades vid eller efter tiden var filen som den såg ut då
                val v = versions.filter { RestoreFmt.time(it) >= at }.minByOrNull { RestoreFmt.time(it) }
                if (v != null) {
                    val f = byStamp.getValue(v).getValue(rel)
                    RestoreFile(rel, f.length(), f.lastModified(), deleted = current[rel] == null, versions = versions)
                } else {
                    val f = current[rel] ?: return@mapNotNull null
                    if (f.lastModified() >= at) null else RestoreFile(rel, f.length(), f.lastModified(), versions = versions)
                }
            }
        }
    }

    /** Vilken version som gäller för [rel] vid [stamp] (null = filen i senaste backupen). */
    fun versionAt(rel: String, stamp: String?): String? {
        val versions = versionsOf(rel)
        if (stamp == null) return if (current.containsKey(rel)) null else versions.firstOrNull()
        val at = RestoreFmt.time(stamp)
        return versions.filter { RestoreFmt.time(it) >= at }.minByOrNull { RestoreFmt.time(it) }
    }

    fun fileFor(rel: String, version: String?): File =
        (if (version == null) current[rel] else byStamp[version]?.get(rel)) ?: throw IOException("Saknas i backupen: $rel")

    override fun copy(rel: String, version: String?, to: File) {
        val src = fileFor(rel, version)
        to.parentFile?.mkdirs()
        src.inputStream().use { i -> to.outputStream().use { o -> i.copyTo(o, 256 * 1024) } }
        to.setLastModified(src.lastModified())
    }
}

/** Backup på en server: bara senaste versionen. */
class RemoteRestore(private val fs: RemoteFs, private val base: String) : RestoreSource {
    override val stamps: List<String> = emptyList()

    private val files by lazy {
        val out = ArrayList<RestoreFile>()
        fun walk(dir: String, rel: String) {
            for (e in fs.list(dir)) {
                if (e.name.startsWith(".")) continue
                val r = if (rel.isEmpty()) e.name else "$rel/${e.name}"
                if (e.isDir) walk(RemotePath.join(dir, e.name), r) else out += RestoreFile(r, e.size, e.modified)
            }
        }
        walk(base, "")
        out.sortedBy { it.rel }
    }

    override fun snapshot(stamp: String?): List<RestoreFile> = files

    override fun copy(rel: String, version: String?, to: File) {
        to.parentFile?.mkdirs()
        fs.download(RemotePath.join(base, rel), to)
    }

    override fun close() = fs.close()
}

object Restorer {
    /** Mappar och filer direkt under [dir] i en ögonblicksbild: (mappnamn, filer). */
    fun children(files: List<RestoreFile>, dir: String): Pair<List<String>, List<RestoreFile>> {
        val prefix = if (dir.isEmpty()) "" else "$dir/"
        val under = files.filter { it.rel.startsWith(prefix) }
        val dirs = under.mapNotNull { it.rel.removePrefix(prefix).substringBefore('/', "").ifEmpty { null } }.distinct().sortedBy { it.lowercase() }
        val direct = under.filter { '/' !in it.rel.removePrefix(prefix) }.sortedBy { it.rel.lowercase() }
        return dirs to direct
    }

    /** Filerna som valts: en vald mapp betyder allt under den. */
    fun selectedFiles(files: List<RestoreFile>, selected: Set<String>): List<RestoreFile> =
        files.filter { f -> selected.any { s -> f.rel == s || f.rel.startsWith("$s/") } }

    /** Ett namn som inte finns: "bild (1).jpg", "bild (2).jpg" ... */
    fun freeName(f: File): File {
        if (!f.exists()) return f
        val base = f.nameWithoutExtension
        val ext = f.extension.let { if (it.isEmpty()) "" else ".$it" }
        var i = 1
        while (true) {
            val c = File(f.parentFile, "$base ($i)$ext")
            if (!c.exists()) return c
            i++
        }
    }

    /**
     * Återställ [files] till [dest]. [versionFor] ger vilken version som ska användas för en fil.
     * Sökvägar som försöker gå utanför [dest] hoppas över.
     */
    fun restore(
        source: RestoreSource,
        files: List<RestoreFile>,
        dest: File,
        conflict: Conflict,
        versionFor: (RestoreFile) -> String?,
        progress: (Int, Int) -> Unit = { _, _ -> },
    ): RestoreResult {
        var ok = 0; var skipped = 0; var failed = 0; var firstError: String? = null
        val destPath = dest.canonicalPath
        files.forEachIndexed { i, f ->
            progress(i, files.size)
            val parts = f.rel.split('/').filter { it.isNotEmpty() && it != "." && it != ".." }
            var to = parts.fold(dest) { d, p -> File(d, p) }
            if (!to.canonicalPath.startsWith(destPath + File.separator)) { failed++; return@forEachIndexed }
            if (to.exists()) when (conflict) {
                Conflict.SKIP -> { skipped++; return@forEachIndexed }
                Conflict.KEEP_BOTH -> to = freeName(to)
                Conflict.OVERWRITE -> {}
            }
            try {
                val tmp = File(to.parentFile, ".${to.name}.milaffat-tmp")
                source.copy(f.rel, versionFor(f), tmp)
                if (to.exists() && !to.delete()) throw IOException("Kunde inte ersätta ${to.name}")
                if (!tmp.renameTo(to)) { tmp.delete(); throw IOException("Kunde inte spara ${to.name}") }
                if (f.time > 0) to.setLastModified(f.time)
                ok++
            } catch (e: Exception) {
                failed++
                if (firstError == null) firstError = "${to.name}: ${e.message ?: e.javaClass.simpleName}"
            }
        }
        progress(files.size, files.size)
        return RestoreResult(ok, skipped, failed, firstError)
    }
}
