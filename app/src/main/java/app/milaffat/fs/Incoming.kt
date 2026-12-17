package app.milaffat.fs

import android.content.Context
import android.content.Intent
import android.net.Uri
import android.os.Build
import android.provider.OpenableColumns
import android.webkit.MimeTypeMap
import app.milaffat.backup.Conflict
import app.milaffat.backup.Restorer
import java.io.File
import java.io.IOException
import java.io.InputStream
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

/** En fil (eller text) som en annan app delar med Milaffat eller ber Milaffat öppna. */
class IncomingItem(val name: String, val size: Long, val open: () -> InputStream)

data class SaveResult(val saved: List<File>, val skipped: Int, val failed: Int, val error: String? = null)

/** Ren logik för att ta emot filer: säkra namn och spara i en mapp. */
object IncomingLogic {
    /** Ett filnamn utan mappdelar eller tecken som inte får finnas i ett namn. */
    fun safeName(raw: String?, fallback: String = "fil"): String {
        val base = (raw ?: "").replace('\\', '/').substringAfterLast('/')
            .replace(Regex("[\\u0000-\\u001f:*?\"<>|]"), "_").trim().trimStart('.')
        return base.take(180).ifEmpty { fallback }
    }

    /** Lägg till en filändelse om namnet saknar en. */
    fun withExtension(name: String, ext: String?): String =
        if (ext.isNullOrEmpty() || name.contains('.')) name else "$name.$ext"

    /** Namn för delad text: ämnet om det finns, annars "Delad text 2026-12-17 1405.txt". */
    fun textName(subject: String?, now: Long, prefix: String): String {
        val s = subject?.let { safeName(it, "") }?.takeIf { it.isNotBlank() }
        val base = s ?: "$prefix ${SimpleDateFormat("yyyy-MM-dd HHmm", Locale.ROOT).format(Date(now))}"
        return if (base.lowercase().endsWith(".txt")) base else "$base.txt"
    }

    /** Spara [items] i [dir]. Finns filen redan väljer [conflict] vad som händer. */
    fun save(items: List<IncomingItem>, dir: File, conflict: Conflict): SaveResult {
        val saved = ArrayList<File>()
        var skipped = 0; var failed = 0; var firstError: String? = null
        if (!dir.isDirectory && !dir.mkdirs()) return SaveResult(emptyList(), 0, items.size, "Mappen går inte att skapa: ${dir.path}")
        for (item in items) {
            var to = File(dir, safeName(item.name))
            if (to.exists()) when (conflict) {
                Conflict.SKIP -> { skipped++; continue }
                Conflict.KEEP_BOTH -> to = Restorer.freeName(to)
                Conflict.OVERWRITE -> {}
            }
            val tmp = File(dir, ".${to.name}.milaffat-tmp")
            try {
                item.open().use { i -> tmp.outputStream().use { o -> i.copyTo(o, 256 * 1024) } }
                if (to.exists() && !to.delete()) throw IOException("Kunde inte ersätta ${to.name}")
                if (!tmp.renameTo(to)) throw IOException("Kunde inte spara ${to.name}")
                saved += to
            } catch (e: Exception) {
                tmp.delete()
                failed++
                if (firstError == null) firstError = "${to.name}: ${e.message ?: e.javaClass.simpleName}"
            }
        }
        return SaveResult(saved, skipped, failed, firstError)
    }
}

/** Läser vad en annan app skickade (Dela eller Öppna med). */
object Incoming {
    private fun prefs(ctx: Context) = ctx.getSharedPreferences("receive", Context.MODE_PRIVATE)

    /** Senast använda mappen för "Spara i Milaffat". */
    fun lastDir(ctx: Context): String? = prefs(ctx).getString("last_dir", null)?.takeIf { File(it).isDirectory }
    fun setLastDir(ctx: Context, dir: String) = prefs(ctx).edit().putString("last_dir", dir).apply()

    fun nameOf(ctx: Context, uri: Uri, mime: String?): String {
        val shown = runCatching {
            ctx.contentResolver.query(uri, arrayOf(OpenableColumns.DISPLAY_NAME), null, null, null)?.use { c ->
                if (c.moveToFirst()) c.getString(0) else null
            }
        }.getOrNull() ?: uri.lastPathSegment
        val ext = (mime ?: runCatching { ctx.contentResolver.getType(uri) }.getOrNull())
            ?.let { MimeTypeMap.getSingleton().getExtensionFromMimeType(it) }
        return IncomingLogic.withExtension(IncomingLogic.safeName(shown), ext)
    }

    fun sizeOf(ctx: Context, uri: Uri): Long = runCatching {
        ctx.contentResolver.query(uri, arrayOf(OpenableColumns.SIZE), null, null, null)?.use { c ->
            if (c.moveToFirst() && !c.isNull(0)) c.getLong(0) else -1L
        }
    }.getOrNull() ?: -1L

    private fun item(ctx: Context, uri: Uri, mime: String?) = IncomingItem(nameOf(ctx, uri, mime), sizeOf(ctx, uri)) {
        ctx.contentResolver.openInputStream(uri) ?: throw IOException("Kan inte läsa $uri")
    }

    @Suppress("DEPRECATION")
    private fun streams(intent: Intent): List<Uri> {
        val out = ArrayList<Uri>()
        when (intent.action) {
            Intent.ACTION_SEND -> (if (Build.VERSION.SDK_INT >= 33) intent.getParcelableExtra(Intent.EXTRA_STREAM, Uri::class.java)
                else intent.getParcelableExtra(Intent.EXTRA_STREAM))?.let { out += it }
            Intent.ACTION_SEND_MULTIPLE -> (if (Build.VERSION.SDK_INT >= 33) intent.getParcelableArrayListExtra(Intent.EXTRA_STREAM, Uri::class.java)
                else intent.getParcelableArrayListExtra(Intent.EXTRA_STREAM))?.let { out += it }
        }
        if (out.isEmpty()) intent.clipData?.let { cd -> for (i in 0 until cd.itemCount) cd.getItemAt(i).uri?.let { out += it } }
        return out.distinct()
    }

    /** Filerna (eller texten) från en delning. */
    fun shared(ctx: Context, intent: Intent, textPrefix: String): List<IncomingItem> {
        val uris = streams(intent)
        val mime = intent.type?.takeIf { !it.contains('*') }
        if (uris.isNotEmpty()) return uris.map { item(ctx, it, if (uris.size == 1) mime else null) }
        val text = intent.getCharSequenceExtra(Intent.EXTRA_TEXT)?.toString() ?: return emptyList()
        val bytes = text.toByteArray()
        val name = IncomingLogic.textName(intent.getStringExtra(Intent.EXTRA_SUBJECT), System.currentTimeMillis(), textPrefix)
        return listOf(IncomingItem(name, bytes.size.toLong()) { bytes.inputStream() })
    }

    /** Filen som en annan app ber Milaffat öppna. */
    fun viewed(ctx: Context, intent: Intent): IncomingItem? {
        val uri = intent.data ?: return null
        if (uri.scheme == "file") {
            val f = File(uri.path ?: return null)
            return IncomingItem(f.name, f.length()) { f.inputStream() }
        }
        return item(ctx, uri, intent.type)
    }

    /** Kopierar filen till appens cache så att visarna kan läsa den. Gamla mottagna filer tas bort. */
    fun toCache(ctx: Context, item: IncomingItem): File {
        val dir = File(ctx.cacheDir, "mottaget")
        dir.listFiles()?.forEach { it.deleteRecursively() }
        val r = IncomingLogic.save(listOf(item), dir, Conflict.OVERWRITE)
        return r.saved.firstOrNull() ?: throw IOException(r.error ?: item.name)
    }

    fun isReceived(ctx: Context, path: String) = path.startsWith(File(ctx.cacheDir, "mottaget").path + "/")
}
