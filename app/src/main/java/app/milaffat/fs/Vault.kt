package app.milaffat.fs

import java.io.ByteArrayOutputStream
import java.io.DataInputStream
import java.io.DataOutputStream
import java.io.EOFException
import java.io.File
import java.io.InputStream
import java.io.OutputStream
import java.security.SecureRandom
import java.util.Base64
import java.util.UUID
import javax.crypto.AEADBadTagException
import javax.crypto.Cipher
import javax.crypto.SecretKeyFactory
import javax.crypto.spec.GCMParameterSpec
import javax.crypto.spec.PBEKeySpec
import javax.crypto.spec.SecretKeySpec

/** En fil i valvet. [name] kan innehålla undermappar, t.ex. "Semester/bild.jpg". */
data class VaultItem(
    val id: String,
    val name: String,
    val size: Long,
    val modified: Long,
    val origin: String,
    val added: Long,
) {
    val fileName: String get() = name.substringAfterLast('/')
    val extension: String get() = fileName.substringAfterLast('.', "").lowercase()
}

class VaultLockedException : IllegalStateException("Valvet är låst")

/**
 * Krypterat valv i en app-privat mapp.
 *
 * - Lösenordet ger en nyckel via PBKDF2-HMAC-SHA256. Den låser upp en slumpad huvudnyckel (AES-256).
 * - Varje fil krypteras i bitar om 64 KB med AES-GCM. Varje bit har eget nummer och en slutmarkering,
 *   så att bitar inte kan bytas, tas bort eller kortas av utan att det märks.
 * - Filnamn, storlek och ursprung ligger i en krypterad lista; filerna på disken heter bara slumpade id.
 */
class Vault(val dir: File, private val iterations: Int = DEFAULT_ITERATIONS) {

    private val meta = File(dir, "valv.meta")
    private val index = File(dir, "valv.index")
    private var key: ByteArray? = null
    private var cache: MutableList<VaultItem>? = null

    val exists: Boolean get() = meta.isFile
    val unlocked: Boolean get() = key != null

    @Synchronized
    fun create(password: CharArray) {
        require(password.isNotEmpty())
        check(!exists) { "Valvet finns redan" }
        dir.mkdirs()
        val master = ByteArray(32).also(rnd::nextBytes)
        writeMeta(password, master)
        key = master
        cache = mutableListOf()
        saveIndex()
    }

    /** Låser upp med lösenord. Fel lösenord ger false. */
    @Synchronized
    fun unlock(password: CharArray): Boolean {
        val m = readMeta() ?: return false
        val kek = derive(password, m.salt, m.iter)
        val master = try {
            gcm(Cipher.DECRYPT_MODE, kek, m.iv).doFinal(m.wrapped)
        } catch (e: AEADBadTagException) {
            return false
        } finally {
            kek.fill(0)
        }
        key = master
        cache = null
        return runCatching { loadIndex(); true }.getOrElse { lock(); false }
    }

    /** Låser upp med en huvudnyckel som sparats bakom fingeravtryck. */
    @Synchronized
    fun unlockWithKey(master: ByteArray): Boolean {
        key = master.copyOf()
        cache = null
        return runCatching { loadIndex(); true }.getOrElse { lock(); false }
    }

    /** Huvudnyckeln (bara när valvet är upplåst), för att spara den bakom fingeravtryck. */
    fun masterKey(): ByteArray = (key ?: throw VaultLockedException()).copyOf()

    @Synchronized
    fun lock() {
        key?.fill(0)
        key = null
        cache = null
    }

    @Synchronized
    fun changePassword(old: CharArray, new: CharArray): Boolean {
        require(new.isNotEmpty())
        val m = readMeta() ?: return false
        val kek = derive(old, m.salt, m.iter)
        val master = try {
            gcm(Cipher.DECRYPT_MODE, kek, m.iv).doFinal(m.wrapped)
        } catch (e: AEADBadTagException) {
            return false
        } finally {
            kek.fill(0)
        }
        writeMeta(new, master)
        master.fill(0)
        return true
    }

    @Synchronized
    fun items(): List<VaultItem> = (cache ?: loadIndex()).sortedBy { it.name.lowercase() }

    fun totalSize(): Long = items().sumOf { it.size }

    /**
     * Krypterar [source] (fil eller mapp) in i valvet. Med [move] tas originalet bort efteråt,
     * men bara om allt gick att kryptera och läsa tillbaka.
     */
    suspend fun add(
        source: File,
        move: Boolean,
        progress: (name: String, done: Long, total: Long) -> Unit = { _, _, _ -> },
    ): List<VaultItem> {
        requireKey()
        val base = source.parentFile
        val files = if (source.isDirectory) source.walkTopDown().filter { it.isFile }.toList() else listOf(source)
        val total = files.sumOf { it.length() }
        var done = 0L
        val added = mutableListOf<VaultItem>()
        for (f in files) {
            val rel = if (base != null) f.relativeTo(base).invariantSeparatorsPath else f.name
            val id = UUID.randomUUID().toString().replace("-", "")
            val target = File(dir, "$id.mvf")
            try {
                f.inputStream().use { inp ->
                    target.outputStream().buffered().use { out ->
                        encryptStream(inp, out) { n -> progress(f.name, done + n, total) }
                    }
                }
            } catch (e: Throwable) {
                target.delete()
                throw e
            }
            done += f.length()
            val item = VaultItem(id, rel, f.length(), f.lastModified(), f.absolutePath, System.currentTimeMillis())
            synchronized(this) {
                val list = cache ?: loadIndex()
                list.add(item)
                saveIndex()
            }
            added.add(item)
        }
        if (move) {
            // Kontrollera att varje fil går att läsa tillbaka innan originalen tas bort
            for (item in added) verify(item)
            FileOps.deleteRecursive(source)
        }
        return added
    }

    /** Läser hela filen och kontrollerar alla bitar. */
    fun verify(item: VaultItem) {
        val sink = object : OutputStream() {
            var n = 0L
            override fun write(b: Int) { n++ }
            override fun write(b: ByteArray, off: Int, len: Int) { n += len }
        }
        open(item).use { it.copyTo(sink, CHUNK) }
        if (sink.n != item.size) throw java.io.IOException("Fel storlek i valvet: ${item.name}")
    }

    /** Ström med den avkrypterade filen. */
    fun open(item: VaultItem): InputStream {
        val k = requireKey()
        return DecryptingStream(File(dir, "${item.id}.mvf").inputStream().buffered(), k)
    }

    /** Avkrypterar till [target]. */
    fun decryptTo(item: VaultItem, target: File, progress: (Long) -> Unit = {}) {
        target.parentFile?.mkdirs()
        try {
            open(item).use { inp ->
                target.outputStream().use { out ->
                    val buf = ByteArray(CHUNK)
                    var n = 0L
                    while (true) {
                        val r = inp.read(buf)
                        if (r < 0) break
                        out.write(buf, 0, r)
                        n += r
                        progress(n)
                    }
                }
            }
            if (item.modified > 0) target.setLastModified(item.modified)
        } catch (e: Throwable) {
            target.delete()
            throw e
        }
    }

    /** Lägger tillbaka filen i [targetDir] (med sina undermappar) och tar bort den ur valvet. */
    fun restore(item: VaultItem, targetDir: File, progress: (Long) -> Unit = {}): File {
        val parts = item.name.split('/').filter { it.isNotEmpty() && it != "." && it != ".." }
        var folder = targetDir
        for (p in parts.dropLast(1)) folder = File(folder, p)
        folder.mkdirs()
        val out = FileOps.uniqueTarget(folder, parts.lastOrNull() ?: item.id)
        decryptTo(item, out, progress)
        delete(item)
        return out
    }

    @Synchronized
    fun delete(item: VaultItem) {
        requireKey()
        val list = cache ?: loadIndex()
        list.removeAll { it.id == item.id }
        saveIndex()
        File(dir, "${item.id}.mvf").delete()
    }

    /** Tar bort hela valvet, även filerna. */
    @Synchronized
    fun destroy() {
        lock()
        dir.deleteRecursively()
    }

    // ---------- Lista ----------

    private fun requireKey(): ByteArray = key ?: throw VaultLockedException()

    private fun loadIndex(): MutableList<VaultItem> {
        val k = requireKey()
        val list = mutableListOf<VaultItem>()
        if (index.isFile) {
            val plain = DecryptingStream(index.inputStream().buffered(), k).use { it.readBytes() }
            DataInputStream(plain.inputStream()).use { d ->
                val n = d.readInt()
                repeat(n) {
                    list.add(VaultItem(d.readUTF(), d.readUTF(), d.readLong(), d.readLong(), d.readUTF(), d.readLong()))
                }
            }
        }
        cache = list
        return list
    }

    private fun saveIndex() {
        val k = requireKey()
        val list = cache ?: mutableListOf()
        val bos = ByteArrayOutputStream()
        DataOutputStream(bos).use { d ->
            d.writeInt(list.size)
            for (i in list) {
                d.writeUTF(i.id); d.writeUTF(i.name); d.writeLong(i.size); d.writeLong(i.modified)
                d.writeUTF(i.origin); d.writeLong(i.added)
            }
        }
        val tmp = File(dir, "valv.index.tmp")
        tmp.outputStream().buffered().use { out -> encryptStream(bos.toByteArray().inputStream(), out, k) {} }
        if (!tmp.renameTo(index)) {
            index.delete()
            if (!tmp.renameTo(index)) throw java.io.IOException("Kunde inte spara valvets lista")
        }
    }

    // ---------- Nycklar ----------

    private class Meta(val salt: ByteArray, val iter: Int, val iv: ByteArray, val wrapped: ByteArray)

    private fun writeMeta(password: CharArray, master: ByteArray) {
        val salt = ByteArray(16).also(rnd::nextBytes)
        val iv = ByteArray(12).also(rnd::nextBytes)
        val kek = derive(password, salt, iterations)
        val wrapped = gcm(Cipher.ENCRYPT_MODE, kek, iv).doFinal(master)
        kek.fill(0)
        val b = Base64.getEncoder()
        val text = "v=1\nsalt=${b.encodeToString(salt)}\niter=$iterations\niv=${b.encodeToString(iv)}\nkey=${b.encodeToString(wrapped)}\n"
        val tmp = File(dir, "valv.meta.tmp")
        tmp.writeText(text)
        if (!tmp.renameTo(meta)) { meta.delete(); tmp.renameTo(meta) }
    }

    private fun readMeta(): Meta? {
        if (!meta.isFile) return null
        val m = meta.readLines().mapNotNull { l -> l.split('=', limit = 2).takeIf { it.size == 2 }?.let { it[0] to it[1] } }.toMap()
        val d = Base64.getDecoder()
        return Meta(
            d.decode(m["salt"] ?: return null),
            m["iter"]?.toIntOrNull() ?: return null,
            d.decode(m["iv"] ?: return null),
            d.decode(m["key"] ?: return null),
        )
    }

    private fun derive(password: CharArray, salt: ByteArray, iter: Int): ByteArray {
        val spec = PBEKeySpec(password, salt, iter, 256)
        return try {
            SecretKeyFactory.getInstance("PBKDF2WithHmacSHA256").generateSecret(spec).encoded
        } finally {
            spec.clearPassword()
        }
    }

    private fun encryptStream(inp: InputStream, out: OutputStream, onProgress: (Long) -> Unit) =
        encryptStream(inp, out, requireKey(), onProgress)

    companion object {
        const val DEFAULT_ITERATIONS = 210_000
        const val CHUNK = 64 * 1024
        private val MAGIC = byteArrayOf('M'.code.toByte(), 'L'.code.toByte(), 'F'.code.toByte(), 'V'.code.toByte(), 1)
        private val rnd = SecureRandom()

        private fun gcm(mode: Int, key: ByteArray, iv: ByteArray, aad: ByteArray? = null): Cipher =
            Cipher.getInstance("AES/GCM/NoPadding").apply {
                init(mode, SecretKeySpec(key, "AES"), GCMParameterSpec(128, iv))
                aad?.let { updateAAD(it) }
            }

        private fun nonce(prefix: ByteArray, i: Int) = ByteArray(12).also {
            System.arraycopy(prefix, 0, it, 0, 8)
            it[8] = (i ushr 24).toByte(); it[9] = (i ushr 16).toByte(); it[10] = (i ushr 8).toByte(); it[11] = i.toByte()
        }

        private fun aad(i: Int, last: Boolean) = byteArrayOf(
            (i ushr 24).toByte(), (i ushr 16).toByte(), (i ushr 8).toByte(), i.toByte(), if (last) 1 else 0,
        )

        /** Format: MAGIC, 8 byte slump, sedan bitar [slut-flagga 1 byte][längd 4 byte][krypterat]. */
        internal fun encryptStream(inp: InputStream, out: OutputStream, key: ByteArray, onProgress: (Long) -> Unit) {
            val prefix = ByteArray(8).also(rnd::nextBytes)
            val d = DataOutputStream(out)
            d.write(MAGIC)
            d.write(prefix)
            var cur = ByteArray(CHUNK)
            var curLen = readFully(inp, cur)
            var next = ByteArray(CHUNK)
            var i = 0
            var done = 0L
            while (true) {
                val nextLen = if (curLen == CHUNK) readFully(inp, next) else 0
                val last = nextLen == 0
                val ct = gcm(Cipher.ENCRYPT_MODE, key, nonce(prefix, i), aad(i, last)).doFinal(cur, 0, curLen)
                d.writeByte(if (last) 1 else 0)
                d.writeInt(ct.size)
                d.write(ct)
                done += curLen
                onProgress(done)
                if (last) break
                i++
                val t = cur; cur = next; next = t; curLen = nextLen
            }
            d.flush()
        }

        private fun readFully(inp: InputStream, buf: ByteArray): Int {
            var n = 0
            while (n < buf.size) {
                val r = inp.read(buf, n, buf.size - n)
                if (r < 0) break
                n += r
            }
            return n
        }
    }

    private class DecryptingStream(private val src: InputStream, private val key: ByteArray) : InputStream() {
        private val d = DataInputStream(src)
        private val prefix = ByteArray(8)
        private var buf = ByteArray(0)
        private var pos = 0
        private var i = 0
        private var finished = false

        init {
            val magic = ByteArray(MAGIC.size)
            d.readFully(magic)
            if (!magic.contentEquals(MAGIC)) throw java.io.IOException("Inte en valvfil")
            d.readFully(prefix)
        }

        private fun fill(): Boolean {
            while (pos >= buf.size) {
                if (finished) return false
                val flag = try { d.readUnsignedByte() } catch (e: EOFException) {
                    throw java.io.IOException("Valvfilen är avkortad")
                }
                val len = d.readInt()
                if (len < 16 || len > CHUNK + 16) throw java.io.IOException("Skadad valvfil")
                val ct = ByteArray(len)
                d.readFully(ct)
                val last = flag == 1
                buf = try {
                    gcm(Cipher.DECRYPT_MODE, key, nonce(prefix, i), aad(i, last)).doFinal(ct)
                } catch (e: AEADBadTagException) {
                    throw java.io.IOException("Valvfilen är skadad eller ändrad")
                }
                pos = 0
                i++
                if (last) finished = true
            }
            return true
        }

        override fun read(): Int = if (!fill()) -1 else buf[pos++].toInt() and 0xFF

        override fun read(b: ByteArray, off: Int, len: Int): Int {
            if (len == 0) return 0
            if (!fill()) return -1
            val n = minOf(len, buf.size - pos)
            System.arraycopy(buf, pos, b, off, n)
            pos += n
            return n
        }

        override fun close() = src.close()
    }
}
