package app.milaffat.fs

import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.ensureActive
import net.lingala.zip4j.ZipFile
import net.lingala.zip4j.exception.ZipException
import net.lingala.zip4j.model.ZipParameters
import net.lingala.zip4j.model.enums.AesKeyStrength
import net.lingala.zip4j.model.enums.CompressionLevel
import net.lingala.zip4j.model.enums.CompressionMethod
import net.lingala.zip4j.model.enums.EncryptionMethod
import org.apache.commons.compress.archivers.sevenz.SevenZArchiveEntry
import org.apache.commons.compress.archivers.sevenz.SevenZFile
import org.apache.commons.compress.archivers.sevenz.SevenZMethod
import org.apache.commons.compress.archivers.sevenz.SevenZMethodConfiguration
import org.apache.commons.compress.archivers.sevenz.SevenZOutputFile
import org.apache.commons.compress.archivers.tar.TarArchiveEntry
import org.apache.commons.compress.archivers.tar.TarArchiveInputStream
import org.apache.commons.compress.archivers.tar.TarArchiveOutputStream
import org.apache.commons.compress.compressors.gzip.GzipCompressorInputStream
import org.apache.commons.compress.compressors.gzip.GzipCompressorOutputStream
import org.apache.commons.compress.compressors.gzip.GzipParameters
import org.apache.commons.compress.PasswordRequiredException
import org.tukaani.xz.LZMA2Options
import java.io.File
import java.io.IOException
import java.io.InputStream
import java.io.OutputStream

enum class ArchiveFormat(val ext: String, val label: String, val supportsPassword: Boolean) {
    ZIP("zip", "ZIP", true),
    SEVEN_Z("7z", "7Z", false),
    TAR_GZ("tar.gz", "TAR.GZ", false),
    TAR("tar", "TAR", false),
}

/** En post i ett arkiv. [path] använder alltid "/" och har inget "/" i slutet. */
data class ArchiveItem(val path: String, val isDir: Boolean, val size: Long, val time: Long) {
    val name: String get() = path.substringAfterLast('/')
}

/** Fel lösenord eller lösenord saknas. */
class PasswordNeededException(val wrong: Boolean) : IOException(if (wrong) "Fel lösenord" else "Lösenord behövs")

/** Skapa och packa upp ZIP (även AES-256), 7Z, TAR, TAR.GZ, GZ och RAR. */
object Archives {
    private val readable = listOf("zip", "7z", "tar", "tar.gz", "tgz", "gz", "rar")

    fun kind(name: String): String? {
        val n = name.lowercase()
        return when {
            n.endsWith(".tar.gz") || n.endsWith(".tgz") -> "tar.gz"
            n.endsWith(".gz") -> "gz"
            else -> n.substringAfterLast('.', "").takeIf { it in readable }
        }
    }

    fun isArchive(name: String) = kind(name) != null

    fun baseName(name: String): String {
        val k = kind(name) ?: return name.substringBeforeLast('.', name)
        val n = name.dropLast(if (name.lowercase().endsWith(".tgz")) 4 else k.length + 1)
        return n.ifEmpty { name }
    }

    /** Är arkivet skyddat med lösenord? */
    fun isEncrypted(f: File): Boolean = when (kind(f.name)) {
        "zip" -> runCatching { ZipFile(f).use { it.isEncrypted } }.getOrDefault(false)
        "7z" -> runCatching {
            SevenZFile.builder().setFile(f).get().use { z ->
                val e = z.nextEntry ?: return@use false
                if (!e.hasStream()) return@use false
                z.getInputStream(e).use { it.read() }
                false
            }
        }.getOrElse { it is PasswordRequiredException || it.cause is PasswordRequiredException }
        "rar" -> runCatching { com.github.junrar.Archive(f).use { a -> a.isEncrypted || a.fileHeaders.any { it.isEncrypted } } }.getOrDefault(false)
        else -> false
    }

    suspend fun pack(
        sources: List<File>,
        dest: File,
        format: ArchiveFormat,
        level: Int = 5,
        password: CharArray? = null,
        onProgress: (name: String, done: Long, total: Long) -> Unit = { _, _, _ -> },
    ) {
        val total = sources.sumOf { FileOps.sizeOf(it) }.coerceAtLeast(1)
        var done = 0L
        val lvl = level.coerceIn(0, 9)
        when (format) {
            ArchiveFormat.ZIP -> {
                val zf = if (password != null && password.isNotEmpty()) ZipFile(dest, password) else ZipFile(dest)
                zf.use { z ->
                    val p = ZipParameters().apply {
                        compressionMethod = if (lvl == 0) CompressionMethod.STORE else CompressionMethod.DEFLATE
                        compressionLevel = when {
                            lvl <= 1 -> CompressionLevel.FASTEST
                            lvl <= 3 -> CompressionLevel.FAST
                            lvl <= 6 -> CompressionLevel.NORMAL
                            lvl <= 8 -> CompressionLevel.MAXIMUM
                            else -> CompressionLevel.ULTRA
                        }
                        if (password != null && password.isNotEmpty()) {
                            isEncryptFiles = true
                            encryptionMethod = EncryptionMethod.AES
                            aesKeyStrength = AesKeyStrength.KEY_STRENGTH_256
                        }
                    }
                    for (s in sources) {
                        currentCoroutineContext().ensureActive()
                        if (s.isDirectory) z.addFolder(s, p) else z.addFile(s, p)
                        done += FileOps.sizeOf(s)
                        onProgress(s.name, done, total)
                    }
                }
            }
            ArchiveFormat.SEVEN_Z -> SevenZOutputFile(dest).use { z ->
                z.setContentMethods(listOf(SevenZMethodConfiguration(SevenZMethod.LZMA2, LZMA2Options(lvl))))
                suspend fun add(f: File, name: String) {
                    currentCoroutineContext().ensureActive()
                    val e: SevenZArchiveEntry = z.createArchiveEntry(f, name)
                    z.putArchiveEntry(e)
                    if (f.isFile) f.inputStream().use { copy(it, { b, o, l -> z.write(b, o, l) }) { n -> done += n; onProgress(f.name, done, total) } }
                    z.closeArchiveEntry()
                    if (f.isDirectory) f.listFiles()?.forEach { add(it, "$name/${it.name}") }
                }
                sources.forEach { add(it, it.name) }
            }
            ArchiveFormat.TAR, ArchiveFormat.TAR_GZ -> {
                val raw: OutputStream = dest.outputStream().buffered()
                val out: OutputStream = if (format == ArchiveFormat.TAR_GZ) {
                    GzipCompressorOutputStream(raw, GzipParameters().apply { compressionLevel = lvl.coerceAtLeast(1) })
                } else raw
                TarArchiveOutputStream(out).use { t ->
                    t.setLongFileMode(TarArchiveOutputStream.LONGFILE_POSIX)
                    t.setBigNumberMode(TarArchiveOutputStream.BIGNUMBER_POSIX)
                    suspend fun add(f: File, name: String) {
                        currentCoroutineContext().ensureActive()
                        t.putArchiveEntry(TarArchiveEntry(f, name))
                        if (f.isFile) f.inputStream().use { copy(it, { b, o, l -> t.write(b, o, l) }) { n -> done += n; onProgress(f.name, done, total) } }
                        t.closeArchiveEntry()
                        if (f.isDirectory) f.listFiles()?.forEach { add(it, "$name/${it.name}") }
                    }
                    sources.forEach { add(it, it.name) }
                }
            }
        }
    }

    /** Packar upp till en ny mapp i [targetDir] (en GZ-fil blir en fil). Returnerar det som skapades. */
    suspend fun unpack(
        archive: File,
        targetDir: File,
        password: CharArray? = null,
        onProgress: (name: String, done: Long, total: Long) -> Unit = { _, _, _ -> },
    ): File {
        val kind = kind(archive.name) ?: throw IOException("Okänt arkiv")
        if (kind == "gz") {
            val out = FileOps.uniqueTarget(targetDir, archive.name.dropLast(3).ifEmpty { "fil" })
            var done = 0L
            GzipCompressorInputStream(archive.inputStream().buffered()).use { input ->
                out.outputStream().use { o -> copy(input, { b, off, l -> o.write(b, off, l) }) { n -> done += n; onProgress(out.name, done, archive.length()) } }
            }
            return out
        }
        val out = FileOps.uniqueTarget(targetDir, baseName(archive.name))
        if (!out.mkdirs()) throw IOException("mkdir ${out.name}")
        try {
            when (kind) {
                "zip" -> unzip(archive, out, password, onProgress)
                "7z" -> un7z(archive, out, password, onProgress)
                "tar", "tar.gz" -> untar(archive, out, kind == "tar.gz", onProgress)
                "rar" -> unrar(archive, out, password, onProgress)
            }
        } catch (e: Throwable) {
            out.deleteRecursively()
            throw e
        }
        return out
    }

    /** Skydd mot "zip slip": inget får hamna utanför målmappen. */
    fun safeTarget(root: File, name: String): File {
        val f = File(root, name)
        val cp = f.canonicalPath
        val rp = root.canonicalPath
        if (cp != rp && !cp.startsWith(rp + File.separator)) throw IOException("Ogiltig sökväg i arkivet: $name")
        return f
    }

    private suspend fun unzip(f: File, out: File, password: CharArray?, onProgress: (String, Long, Long) -> Unit) {
        val zf = if (password != null) ZipFile(f, password) else ZipFile(f)
        zf.use { z ->
            z.charset = Charsets.UTF_8
            if (z.isEncrypted && (password == null || password.isEmpty())) throw PasswordNeededException(false)
            val headers = z.fileHeaders
            val total = headers.sumOf { it.uncompressedSize.coerceAtLeast(0) }.coerceAtLeast(1)
            var done = 0L
            for (h in headers) {
                currentCoroutineContext().ensureActive()
                val t = safeTarget(out, h.fileName)
                if (h.isDirectory) { t.mkdirs(); continue }
                t.parentFile?.mkdirs()
                try {
                    z.getInputStream(h).use { input ->
                        t.outputStream().use { o -> copy(input, { b, off, l -> o.write(b, off, l) }) { n -> done += n; onProgress(t.name, done, total) } }
                    }
                } catch (e: ZipException) {
                    if (e.type == ZipException.Type.WRONG_PASSWORD || e.message?.contains("password", true) == true) throw PasswordNeededException(true)
                    throw e
                } catch (e: IOException) {
                    val c = e.cause
                    if (c is ZipException && c.type == ZipException.Type.WRONG_PASSWORD) throw PasswordNeededException(true)
                    if (e.message?.contains("Wrong Password", true) == true) throw PasswordNeededException(true)
                    throw e
                }
                if (h.lastModifiedTimeEpoch > 0) t.setLastModified(h.lastModifiedTimeEpoch)
            }
        }
    }

    private suspend fun un7z(f: File, out: File, password: CharArray?, onProgress: (String, Long, Long) -> Unit) {
        val b = SevenZFile.builder().setFile(f)
        if (password != null) b.setPassword(password)
        try {
            b.get().use { z ->
                val entries = z.entries.toList()
                val total = entries.sumOf { it.size.coerceAtLeast(0) }.coerceAtLeast(1)
                var done = 0L
                while (true) {
                    currentCoroutineContext().ensureActive()
                    val e = z.nextEntry ?: break
                    val t = safeTarget(out, e.name)
                    if (e.isDirectory) { t.mkdirs(); continue }
                    t.parentFile?.mkdirs()
                    t.outputStream().use { o ->
                        if (e.hasStream()) z.getInputStream(e).use { input ->
                            copy(input, { buf, off, l -> o.write(buf, off, l) }) { n -> done += n; onProgress(t.name, done, total) }
                        }
                    }
                    if (e.hasLastModifiedDate) t.setLastModified(e.lastModifiedDate.time)
                }
            }
        } catch (e: PasswordRequiredException) {
            throw PasswordNeededException(false)
        } catch (e: IOException) {
            if (password != null && e !is PasswordNeededException &&
                (e.message?.contains("corrupt", true) == true || e.message?.contains("password", true) == true || e.javaClass.simpleName.contains("Checksum"))
            ) throw PasswordNeededException(true)
            throw e
        }
    }

    private suspend fun untar(f: File, out: File, gz: Boolean, onProgress: (String, Long, Long) -> Unit) {
        val raw: InputStream = f.inputStream().buffered()
        TarArchiveInputStream(if (gz) GzipCompressorInputStream(raw) else raw).use { t ->
            var done = 0L
            val total = f.length().coerceAtLeast(1)
            while (true) {
                currentCoroutineContext().ensureActive()
                val e = t.nextEntry ?: break
                val target = safeTarget(out, e.name)
                if (e.isDirectory) { target.mkdirs(); continue }
                if (e.isSymbolicLink || e.isLink) continue
                target.parentFile?.mkdirs()
                target.outputStream().use { o -> copy(t, { b, off, l -> o.write(b, off, l) }) { n -> done += n; onProgress(target.name, done, total) } }
                target.setLastModified(e.modTime.time)
            }
        }
    }

    private suspend fun unrar(f: File, out: File, password: CharArray?, onProgress: (String, Long, Long) -> Unit) {
        try {
            com.github.junrar.Archive(f, password?.let { String(it) }).use { a ->
                if ((a.isEncrypted || a.fileHeaders.any { it.isEncrypted }) && password == null) throw PasswordNeededException(false)
                val headers = a.fileHeaders
                val total = headers.sumOf { it.fullUnpackSize.coerceAtLeast(0) }.coerceAtLeast(1)
                var done = 0L
                for (h in headers) {
                    currentCoroutineContext().ensureActive()
                    val name = h.fileName.replace('\\', '/')
                    val t = safeTarget(out, name)
                    if (h.isDirectory) { t.mkdirs(); continue }
                    t.parentFile?.mkdirs()
                    t.outputStream().use { o -> a.extractFile(h, o) }
                    done += h.fullUnpackSize
                    onProgress(t.name, done, total)
                }
            }
        } catch (e: com.github.junrar.exception.UnsupportedRarV5Exception) {
            throw IOException("RAR5 kan inte packas upp ännu")
        } catch (e: com.github.junrar.exception.CrcErrorException) {
            if (password != null) throw PasswordNeededException(true)
            throw e
        }
    }

    private suspend fun copy(input: InputStream, write: (ByteArray, Int, Int) -> Unit, onBytes: (Long) -> Unit) {
        val buf = ByteArray(128 * 1024)
        var since = 0L
        while (true) {
            currentCoroutineContext().ensureActive()
            val n = input.read(buf)
            if (n < 0) break
            write(buf, 0, n)
            since += n
            if (since >= 256 * 1024) { onBytes(since); since = 0 }
        }
        if (since > 0) onBytes(since)
    }

    /** Visa innehåll: alla poster i arkivet, även mappar som bara finns underförstått i sökvägarna. */
    fun list(f: File, password: CharArray? = null): List<ArchiveItem> {
        val raw: List<ArchiveItem> = when (kind(f.name)) {
            "zip" -> (if (password != null) ZipFile(f, password) else ZipFile(f)).use { z ->
                z.charset = Charsets.UTF_8
                z.fileHeaders.map { ArchiveItem(it.fileName, it.isDirectory, it.uncompressedSize, it.lastModifiedTimeEpoch) }
            }
            "7z" -> try {
                val b = SevenZFile.builder().setFile(f)
                if (password != null) b.setPassword(password)
                b.get().use { z -> z.entries.map { ArchiveItem(it.name, it.isDirectory, it.size, if (it.hasLastModifiedDate) it.lastModifiedDate.time else 0L) } }
            } catch (e: PasswordRequiredException) {
                throw PasswordNeededException(false)
            } catch (e: IOException) {
                if (password != null && e !is PasswordNeededException) throw PasswordNeededException(true)
                throw e
            }
            "tar", "tar.gz" -> {
                val input: InputStream = f.inputStream().buffered()
                TarArchiveInputStream(if (kind(f.name) == "tar.gz") GzipCompressorInputStream(input) else input).use { t ->
                    generateSequence { t.nextEntry }
                        .filter { !it.isSymbolicLink && !it.isLink }
                        .map { ArchiveItem(it.name, it.isDirectory, it.size, it.modTime.time) }
                        .toList()
                }
            }
            "rar" -> try {
                com.github.junrar.Archive(f, password?.let { String(it) }).use { a ->
                    a.fileHeaders.map { ArchiveItem(it.fileName.replace('\\', '/'), it.isDirectory, it.fullUnpackSize, it.mTime?.time ?: 0L) }
                }
            } catch (e: com.github.junrar.exception.UnsupportedRarV5Exception) {
                throw IOException("RAR5 kan inte läsas ännu")
            }
            "gz" -> listOf(ArchiveItem(f.name.dropLast(3).ifEmpty { "fil" }, false, -1, f.lastModified()))
            else -> throw IOException("Okänt arkiv")
        }
        return withParents(raw.map { it.copy(path = it.path.replace('\\', '/').trim('/')) }.filter { it.path.isNotEmpty() })
    }

    /** Lägg till mappar som saknas som egna poster (t.ex. "a/b/c.txt" ger "a" och "a/b"). */
    fun withParents(items: List<ArchiveItem>): List<ArchiveItem> {
        val byPath = LinkedHashMap<String, ArchiveItem>()
        items.forEach { byPath[it.path] = it }
        for (it in items) {
            var p = it.path.substringBeforeLast('/', "")
            while (p.isNotEmpty() && byPath[p] == null) {
                byPath[p] = ArchiveItem(p, true, 0, 0)
                p = p.substringBeforeLast('/', "")
            }
        }
        return byPath.values.toList()
    }

    /** Poster direkt under [dir] ("" = roten): mappar först, sedan filer, i namnordning. */
    fun children(items: List<ArchiveItem>, dir: String): List<ArchiveItem> {
        val prefix = if (dir.isEmpty()) "" else "$dir/"
        return items
            .filter { it.path.startsWith(prefix) && it.path.length > prefix.length && '/' !in it.path.substring(prefix.length) }
            .sortedWith(compareBy<ArchiveItem>({ !it.isDir }, { it.name.lowercase() }))
    }

    /** Antal filer (inte mappar) i och under [dir]. */
    fun fileCount(items: List<ArchiveItem>, dir: String): Int {
        val prefix = if (dir.isEmpty()) "" else "$dir/"
        return items.count { !it.isDir && it.path.startsWith(prefix) }
    }

    /** Packa upp en enda fil ur arkivet till [target]. Kastar [PasswordNeededException] om lösenord saknas eller är fel. */
    fun extractOne(f: File, entry: String, target: File, password: CharArray? = null): File {
        target.parentFile?.mkdirs()
        val k = kind(f.name)
        try {
            when (k) {
                "zip" -> (if (password != null) ZipFile(f, password) else ZipFile(f)).use { z ->
                    z.charset = Charsets.UTF_8
                    val h = z.fileHeaders.firstOrNull { it.fileName.trim('/') == entry } ?: throw IOException("Saknas: $entry")
                    if (h.isEncrypted && (password == null || password.isEmpty())) throw PasswordNeededException(false)
                    try {
                        z.getInputStream(h).use { input -> target.outputStream().use { input.copyTo(it) } }
                    } catch (e: ZipException) {
                        if (e.type == ZipException.Type.WRONG_PASSWORD || e.message?.contains("password", true) == true) throw PasswordNeededException(true)
                        throw e
                    } catch (e: IOException) {
                        if (e is PasswordNeededException) throw e
                        val c = e.cause
                        if (c is ZipException && c.type == ZipException.Type.WRONG_PASSWORD) throw PasswordNeededException(true)
                        if (e.message?.contains("Wrong Password", true) == true) throw PasswordNeededException(true)
                        throw e
                    }
                }
                "7z" -> {
                    val b = SevenZFile.builder().setFile(f)
                    if (password != null) b.setPassword(password)
                    try {
                        b.get().use { z ->
                            while (true) {
                                val e = z.nextEntry ?: throw IOException("Saknas: $entry")
                                if (e.name.trim('/') != entry) continue
                                target.outputStream().use { o -> if (e.hasStream()) z.getInputStream(e).use { it.copyTo(o) } }
                                break
                            }
                        }
                    } catch (e: PasswordRequiredException) {
                        throw PasswordNeededException(false)
                    } catch (e: IOException) {
                        if (password != null && e !is PasswordNeededException && !e.message.orEmpty().startsWith("Saknas")) throw PasswordNeededException(true)
                        throw e
                    }
                }
                "tar", "tar.gz" -> {
                    val raw: InputStream = f.inputStream().buffered()
                    TarArchiveInputStream(if (k == "tar.gz") GzipCompressorInputStream(raw) else raw).use { t ->
                        while (true) {
                            val e = t.nextEntry ?: throw IOException("Saknas: $entry")
                            if (e.name.trim('/') != entry) continue
                            target.outputStream().use { t.copyTo(it) }
                            break
                        }
                    }
                }
                "rar" -> try {
                    com.github.junrar.Archive(f, password?.let { String(it) }).use { a ->
                        val h = a.fileHeaders.firstOrNull { it.fileName.replace('\\', '/').trim('/') == entry } ?: throw IOException("Saknas: $entry")
                        if (h.isEncrypted && password == null) throw PasswordNeededException(false)
                        target.outputStream().use { a.extractFile(h, it) }
                    }
                } catch (e: com.github.junrar.exception.CrcErrorException) {
                    if (password != null) throw PasswordNeededException(true)
                    throw e
                }
                "gz" -> GzipCompressorInputStream(f.inputStream().buffered()).use { input -> target.outputStream().use { input.copyTo(it) } }
                else -> throw IOException("Okänt arkiv")
            }
        } catch (e: Throwable) {
            target.delete()
            throw e
        }
        return target
    }

    /** 0–4: hur starkt lösenordet är. */
    fun strength(pw: String): Int {
        if (pw.isEmpty()) return 0
        var s = 0
        if (pw.length >= 8) s++
        if (pw.length >= 12) s++
        if (pw.any { it.isDigit() } && pw.any { it.isLetter() }) s++
        if (pw.any { !it.isLetterOrDigit() } || (pw.any { it.isUpperCase() } && pw.any { it.isLowerCase() })) s++
        return s.coerceIn(1, 4)
    }
}
