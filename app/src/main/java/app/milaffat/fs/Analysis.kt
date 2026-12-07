package app.milaffat.fs

import java.io.File
import java.io.RandomAccessFile
import java.security.MessageDigest

/** Typ av fil för lagringskartan. */
enum class Category { VIDEO, IMAGES, AUDIO, DOCUMENTS, APPS, ARCHIVES, OTHER }

object Categories {
    private val video = setOf("mp4", "mkv", "webm", "3gp", "mov", "m4v", "ts", "avi", "mpg", "mpeg", "wmv", "flv")
    private val images = setOf("jpg", "jpeg", "png", "gif", "webp", "bmp", "heic", "heif", "avif", "dng", "raw", "svg")
    private val audio = setOf("mp3", "flac", "ogg", "oga", "wav", "m4a", "aac", "opus", "amr", "mid", "midi", "wma", "3ga", "mka")
    private val docs = setOf(
        "pdf", "doc", "docx", "odt", "rtf", "txt", "md", "xls", "xlsx", "ods", "csv", "ppt", "pptx", "odp",
        "epub", "json", "xml", "html", "htm",
    )
    private val archives = setOf("zip", "7z", "rar", "tar", "gz", "tgz", "bz2", "xz")

    fun of(name: String): Category = when (name.substringAfterLast('.', "").lowercase()) {
        in video -> Category.VIDEO
        in images -> Category.IMAGES
        in audio -> Category.AUDIO
        in docs -> Category.DOCUMENTS
        "apk", "apks", "xapk" -> Category.APPS
        in archives -> Category.ARCHIVES
        else -> Category.OTHER
    }
}

data class FileInfo(val path: String, val name: String, val size: Long, val modified: Long)

data class StorageReport(
    val bytes: Map<Category, Long>,
    val counts: Map<Category, Int>,
    val largest: List<FileInfo>,
    val apks: List<FileInfo>,
    val files: Int,
)

/** Går igenom en mapp och räknar hur mycket varje typ tar. */
object StorageScan {
    /** Mappar som inte går att läsa eller som är systemets. */
    private fun skip(dir: File, root: File): Boolean {
        val rel = dir.absolutePath.removePrefix(root.absolutePath).trimStart('/')
        return rel == "Android/data" || rel == "Android/obb"
    }

    inline fun walk(root: File, crossinline onFile: (File) -> Unit) {
        val stack = ArrayDeque<File>()
        stack.add(root)
        while (stack.isNotEmpty()) {
            val d = stack.removeLast()
            val list = d.listFiles() ?: continue
            for (f in list) {
                if (f.isDirectory) {
                    if (!java.nio.file.Files.isSymbolicLink(f.toPath()) && !skipDir(f, root)) stack.add(f)
                } else if (f.isFile) {
                    onFile(f)
                }
            }
        }
    }

    fun skipDir(dir: File, root: File) = skip(dir, root)

    fun scan(root: File, largestCount: Int = 10, onProgress: (Int) -> Unit = {}): StorageReport {
        val bytes = HashMap<Category, Long>()
        val counts = HashMap<Category, Int>()
        val largest = java.util.PriorityQueue<FileInfo>(compareBy { it.size })
        val apks = mutableListOf<FileInfo>()
        var n = 0
        walk(root) { f ->
            val size = f.length()
            val c = Categories.of(f.name)
            bytes[c] = (bytes[c] ?: 0L) + size
            counts[c] = (counts[c] ?: 0) + 1
            val info = FileInfo(f.absolutePath, f.name, size, f.lastModified())
            largest.add(info)
            if (largest.size > largestCount) largest.poll()
            if (c == Category.APPS) apks += info
            n++
            if (n % 500 == 0) onProgress(n)
        }
        onProgress(n)
        return StorageReport(bytes, counts, largest.sortedByDescending { it.size }, apks.sortedByDescending { it.size }, n)
    }
}

enum class DupMode { CONTENT, NAME, SIZE, SIMILAR_IMAGES }

data class DupGroup(val key: String, val files: List<FileInfo>) {
    val size: Long get() = files.firstOrNull()?.size ?: 0
    /** Det som frigörs om alla utom en tas bort. */
    val wasted: Long get() = files.drop(1).sumOf { it.size }
}

/** Hittar dubbletter. */
object Duplicates {
    private const val SAMPLE = 64 * 1024

    fun find(
        roots: List<File>,
        mode: DupMode,
        minSize: Long = 1,
        imageHash: ((File) -> Long?)? = null,
        onProgress: (Int) -> Unit = {},
    ): List<DupGroup> {
        val all = ArrayList<FileInfo>()
        var n = 0
        roots.forEach { r ->
            StorageScan.walk(r) { f ->
                val s = f.length()
                if (s >= minSize && !f.name.startsWith(".")) all += FileInfo(f.absolutePath, f.name, s, f.lastModified())
                n++
                if (n % 500 == 0) onProgress(n)
            }
        }
        onProgress(n)
        val groups: List<List<FileInfo>> = when (mode) {
            DupMode.NAME -> all.groupBy { it.name.lowercase() }.values.filter { it.size > 1 }
            DupMode.SIZE -> all.groupBy { it.size }.values.filter { it.size > 1 }
            DupMode.CONTENT -> all.groupBy { it.size }.values.filter { it.size > 1 }
                .flatMap { sameSize ->
                    sameSize.groupBy { quickHash(File(it.path)) }.values.filter { it.size > 1 }
                        .flatMap { q -> q.groupBy { fullHash(File(it.path)) }.values.filter { it.size > 1 } }
                }
            DupMode.SIMILAR_IMAGES -> {
                val hasher = imageHash ?: return emptyList()
                val imgs = all.filter { Categories.of(it.name) == Category.IMAGES }
                    .mapNotNull { f -> hasher(File(f.path))?.let { f to it } }
                similar(imgs)
            }
        }
        return groups.map { g ->
            val sorted = g.sortedBy { it.modified }
            DupGroup(sorted.first().path, sorted)
        }.sortedByDescending { it.wasted }
    }

    /** Grupperar bilder vars hash skiljer på högst [maxDistance] bitar. */
    fun similar(items: List<Pair<FileInfo, Long>>, maxDistance: Int = 6): List<List<FileInfo>> {
        val used = BooleanArray(items.size)
        val out = mutableListOf<List<FileInfo>>()
        for (i in items.indices) {
            if (used[i]) continue
            val g = mutableListOf(items[i].first)
            for (j in i + 1 until items.size) {
                if (!used[j] && java.lang.Long.bitCount(items[i].second xor items[j].second) <= maxDistance) {
                    used[j] = true
                    g += items[j].first
                }
            }
            if (g.size > 1) { used[i] = true; out += g }
        }
        return out
    }

    /** Vilka filer som ska bort om man behåller den äldsta (eller nyaste) i varje grupp. */
    fun autoSelect(groups: List<DupGroup>, keepNewest: Boolean): Set<String> =
        groups.flatMap { g ->
            val keep = if (keepNewest) g.files.maxBy { it.modified } else g.files.minBy { it.modified }
            g.files.filter { it.path != keep.path }.map { it.path }
        }.toSet()

    private fun quickHash(f: File): String = runCatching {
        val md = MessageDigest.getInstance("SHA-256")
        RandomAccessFile(f, "r").use { raf ->
            val len = raf.length()
            val buf = ByteArray(minOf(SAMPLE.toLong(), len).toInt())
            raf.readFully(buf)
            md.update(buf)
            if (len > SAMPLE * 2) {
                raf.seek(len - SAMPLE)
                raf.readFully(buf)
                md.update(buf)
            }
        }
        hex(md.digest())
    }.getOrDefault("err:" + f.path)

    fun fullHash(f: File): String = runCatching {
        val md = MessageDigest.getInstance("SHA-256")
        f.inputStream().use { s ->
            val buf = ByteArray(256 * 1024)
            while (true) {
                val r = s.read(buf)
                if (r < 0) break
                md.update(buf, 0, r)
            }
        }
        hex(md.digest())
    }.getOrDefault("err:" + f.path)

    private fun hex(b: ByteArray) = b.joinToString("") { "%02x".format(it) }
}
