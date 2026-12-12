package app.milaffat.fs

import android.content.ActivityNotFoundException
import android.content.ComponentName
import android.content.Context
import android.content.Intent
import android.content.SharedPreferences
import android.content.pm.PackageManager
import app.milaffat.R
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import java.io.File

/** En app som kan öppna en fil. */
data class AppTarget(val pkg: String, val cls: String, val label: String)

/** Vad användaren valt för en filtyp. */
sealed interface OpenWithChoice {
    /** Inget val: som vanligt (Milaffat om den kan, annars Android). */
    data object Default : OpenWithChoice
    data object Milaffat : OpenWithChoice
    data object Ask : OpenWithChoice
    data class App(val app: AppTarget) : OpenWithChoice
}

/** Vad som ska hända när en fil öppnas. */
enum class OpenDecision { DEFAULT, MILAFFAT, ASK, APP }

/** Ren logik utan Android: spara som text och bestäm vad som händer. */
object OpenWithLogic {
    fun encode(c: OpenWithChoice): String? = when (c) {
        OpenWithChoice.Default -> null
        OpenWithChoice.Milaffat -> "milaffat"
        OpenWithChoice.Ask -> "ask"
        is OpenWithChoice.App -> "app:${c.app.pkg}/${c.app.cls}|${c.app.label}"
    }

    fun decode(s: String?): OpenWithChoice = when {
        s == null || s.isEmpty() -> OpenWithChoice.Default
        s == "milaffat" -> OpenWithChoice.Milaffat
        s == "ask" -> OpenWithChoice.Ask
        s.startsWith("app:") -> {
            val body = s.removePrefix("app:")
            val comp = body.substringBefore('|')
            val pkg = comp.substringBefore('/')
            val cls = comp.substringAfter('/', "")
            if (pkg.isEmpty() || cls.isEmpty()) OpenWithChoice.Default
            else OpenWithChoice.App(AppTarget(pkg, cls, body.substringAfter('|', pkg)))
        }
        else -> OpenWithChoice.Default
    }

    /**
     * [milaffatCan]: Milaffat har en egen visare för typen. [installed]: appen finns kvar på telefonen.
     * En app som avinstallerats ger [OpenDecision.ASK].
     */
    fun decide(c: OpenWithChoice, milaffatCan: Boolean, installed: (AppTarget) -> Boolean): OpenDecision = when (c) {
        OpenWithChoice.Default -> OpenDecision.DEFAULT
        OpenWithChoice.Milaffat -> if (milaffatCan) OpenDecision.MILAFFAT else OpenDecision.DEFAULT
        OpenWithChoice.Ask -> OpenDecision.ASK
        is OpenWithChoice.App -> if (installed(c.app)) OpenDecision.APP else OpenDecision.ASK
    }

    /** Filtyper som visas i Inställningar, i grupper. Typer som valts men inte finns här hamnar i "Övriga". */
    val groups: List<Pair<Int, List<String>>> = listOf(
        R.string.ow_group_images to listOf("jpg", "png", "gif", "webp", "heic"),
        R.string.ow_group_video to listOf("mp4", "mkv", "webm", "avi", "mov"),
        R.string.ow_group_music to listOf("mp3", "flac", "ogg", "m4a", "wav"),
        R.string.ow_group_text to listOf("txt", "md", "json", "xml", "csv", "log", "html"),
        R.string.ow_group_documents to listOf("pdf", "docx", "doc", "odt", "xlsx", "pptx"),
        R.string.ow_group_archives to listOf("zip", "7z", "rar", "tar", "gz"),
        R.string.ow_group_certs to listOf("cer", "crt", "pem", "p12", "pfx"),
        R.string.ow_group_other to listOf("apk", "epub"),
    )

    /** Grupperna plus de typer användaren valt app för som inte finns i listan. */
    fun groupsWith(chosen: Set<String>): List<Pair<Int, List<String>>> {
        val known = groups.flatMap { it.second }.toSet()
        val extra = chosen.filter { it !in known }.sorted()
        return if (extra.isEmpty()) groups else groups.map { (g, l) -> if (g == R.string.ow_group_other) g to (l + extra) else g to l }
    }
}

/** Sparade val per filtyp och hjälp för att hitta och starta appar. */
object OpenWith {
    private var prefs: SharedPreferences? = null
    private val _state = MutableStateFlow<Map<String, String>>(emptyMap())
    val state: StateFlow<Map<String, String>> = _state

    fun init(ctx: Context) {
        val p = ctx.getSharedPreferences("open_with", Context.MODE_PRIVATE)
        prefs = p
        _state.value = p.all.mapNotNull { (k, v) -> (v as? String)?.let { k to it } }.toMap()
    }

    fun get(ext: String): OpenWithChoice = OpenWithLogic.decode(_state.value[ext.lowercase()])

    fun set(ext: String, choice: OpenWithChoice) {
        val key = ext.lowercase()
        val v = OpenWithLogic.encode(choice)
        prefs?.edit()?.apply { if (v == null) remove(key) else putString(key, v) }?.apply()
        _state.value = _state.value.toMutableMap().apply { if (v == null) remove(key) else put(key, v) }
    }

    fun reset() {
        prefs?.edit()?.clear()?.apply()
        _state.value = emptyMap()
    }

    /** Har Milaffat en egen visare för filtypen? */
    fun milaffatCan(ext: String): Boolean {
        val e = ext.lowercase()
        return app.milaffat.ui.viewer.Viewers.kindFor(e) != null || e in app.milaffat.media.MediaFormats.audio ||
            Archives.isArchive("x.$e") || Certs.isCert(e)
    }

    private fun viewIntent(ctx: Context, file: File): Intent = Intent(Intent.ACTION_VIEW).apply {
        setDataAndType(Intents.uriFor(ctx, file), Intents.mimeOf(file))
        addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION or Intent.FLAG_GRANT_WRITE_URI_PERMISSION)
    }

    /** Appar på telefonen som kan öppna filen (inte Milaffat själv). */
    fun appsFor(ctx: Context, file: File): List<AppTarget> {
        val pm = ctx.packageManager
        @Suppress("DEPRECATION")
        val list = pm.queryIntentActivities(viewIntent(ctx, file), PackageManager.MATCH_DEFAULT_ONLY)
        return list.filter { it.activityInfo.packageName != ctx.packageName }
            .map { AppTarget(it.activityInfo.packageName, it.activityInfo.name, it.loadLabel(pm).toString()) }
            .distinctBy { it.pkg to it.cls }
            .sortedBy { it.label.lowercase() }
    }

    /** Appar för en filtyp, utan att någon fil behövs. */
    fun appsForExt(ctx: Context, ext: String): List<AppTarget> = appsFor(ctx, File(ctx.cacheDir, "typ.$ext"))

    fun installed(ctx: Context, app: AppTarget): Boolean = runCatching {
        ctx.packageManager.getActivityInfo(ComponentName(app.pkg, app.cls), 0); true
    }.getOrDefault(false)

    /** Öppna filen i en bestämd app. Falskt om det inte gick. */
    fun launch(ctx: Context, file: File, app: AppTarget): Boolean = try {
        ctx.startActivity(viewIntent(ctx, file).setComponent(ComponentName(app.pkg, app.cls)).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK))
        true
    } catch (e: ActivityNotFoundException) {
        false
    } catch (e: SecurityException) {
        false
    }

    fun icon(ctx: Context, app: AppTarget) = runCatching { ctx.packageManager.getActivityIcon(ComponentName(app.pkg, app.cls)) }.getOrNull()
}
