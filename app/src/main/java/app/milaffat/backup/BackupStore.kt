package app.milaffat.backup

import android.content.Context
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import org.json.JSONArray
import org.json.JSONObject
import java.io.File
import java.util.UUID

enum class BackupMode { COPY_NEW, MIRROR }

data class BackupJob(
    val id: String = UUID.randomUUID().toString(),
    val name: String,
    val source: String,
    /** Tom = mapp på telefonen ([targetPath] är en full sökväg). Annars id för en sparad nätverksanslutning. */
    val connId: String = "",
    val targetPath: String,
    val repeat: Repeat = Repeat.DAILY,
    val hour: Int = 2,
    val day: Int = java.util.Calendar.SUNDAY,
    val mode: BackupMode = BackupMode.COPY_NEW,
    val keepDays: Int = 30,
    val wifiOnly: Boolean = true,
    val chargingOnly: Boolean = false,
    val batteryMin: Boolean = true,
    val enabled: Boolean = true,
    val lastRun: Long = 0,
    val lastCopied: Int = 0,
    val lastBytes: Long = 0,
    val lastError: String? = null,
    val minute: Int = 0,
    /** Disk (SD-kort, USB, SSD) som målet ligger på. Tomt = telefonens minne eller nätverk. */
    val disk: DiskRef = DiskRef("", 0, "", ""),
    /** Sökvägen på disken, från diskens rot. */
    val diskRel: String = "",
    /** Senaste körningen blev av för att disken saknades eller var fel disk. */
    val missed: Boolean = false,
) {
    val isRemote: Boolean get() = connId.isNotEmpty()
    val onDisk: Boolean get() = !isRemote && disk.isSet
}

data class BackupRun(val jobId: String, val name: String, val time: Long, val copied: Int, val bytes: Long, val error: String?)

/** Sparar jobben, historiken och vilka filer som redan kopierats. */
object BackupStore {
    private const val PREFS = "backup"
    private lateinit var ctx: Context
    private val _jobs = MutableStateFlow<List<BackupJob>>(emptyList())
    val jobs: StateFlow<List<BackupJob>> = _jobs
    private val _runs = MutableStateFlow<List<BackupRun>>(emptyList())
    val runs: StateFlow<List<BackupRun>> = _runs
    private val _running = MutableStateFlow<Set<String>>(emptySet())
    /** Jobb som körs just nu. */
    val running: StateFlow<Set<String>> = _running

    fun init(context: Context) {
        ctx = context.applicationContext
        _jobs.value = loadJobs()
        _runs.value = loadRuns()
    }

    private fun prefs() = ctx.getSharedPreferences(PREFS, Context.MODE_PRIVATE)

    fun get(id: String) = _jobs.value.firstOrNull { it.id == id }

    /** Körningar för ett jobb, senaste först. */
    fun runsFor(id: String): List<BackupRun> = _runs.value.filter { it.jobId == id }

    /** Senaste lyckade körning för ett jobb (0 = ingen). */
    fun lastOk(id: String): Long = runsFor(id).firstOrNull { it.error == null }?.time ?: 0L

    @Synchronized
    fun save(job: BackupJob) {
        val list = _jobs.value.toMutableList()
        val i = list.indexOfFirst { it.id == job.id }
        if (i >= 0) list[i] = job else list.add(job)
        persist(list)
    }

    @Synchronized
    fun delete(id: String) {
        persist(_jobs.value.filterNot { it.id == id })
        stateFile(id).delete()
    }

    internal fun setRunning(id: String, on: Boolean) {
        _running.value = if (on) _running.value + id else _running.value - id
    }

    @Synchronized
    fun record(job: BackupJob, r: BackupResult, time: Long = System.currentTimeMillis(), missed: Boolean = false) {
        get(job.id)?.let { save(it.copy(lastRun = time, lastCopied = r.copied, lastBytes = r.bytes, lastError = r.error, missed = missed)) }
        val runs = (listOf(BackupRun(job.id, job.name, time, r.copied, r.bytes, r.error)) + _runs.value).take(200)
        _runs.value = runs
        val a = JSONArray()
        runs.forEach { a.put(JSONObject().put("job", it.jobId).put("name", it.name).put("t", it.time).put("n", it.copied).put("b", it.bytes).put("e", it.error ?: "")) }
        prefs().edit().putString("runs", a.toString()).apply()
    }

    private fun persist(list: List<BackupJob>) {
        _jobs.value = list
        val a = JSONArray()
        list.forEach { j ->
            a.put(
                JSONObject().put("id", j.id).put("name", j.name).put("src", j.source).put("conn", j.connId).put("dst", j.targetPath)
                    .put("rep", j.repeat.name).put("h", j.hour).put("d", j.day).put("mode", j.mode.name).put("keep", j.keepDays)
                    .put("wifi", j.wifiOnly).put("chg", j.chargingOnly).put("bat", j.batteryMin).put("on", j.enabled)
                    .put("last", j.lastRun).put("ln", j.lastCopied).put("lb", j.lastBytes).put("le", j.lastError ?: "")
                    .put("m", j.minute).put("du", j.disk.uuid).put("ds", j.disk.size).put("dm", j.disk.marker).put("dl", j.disk.label)
                    .put("dr", j.diskRel).put("miss", j.missed),
            )
        }
        prefs().edit().putString("jobs", a.toString()).apply()
    }

    private fun loadJobs(): List<BackupJob> = runCatching {
        val a = JSONArray(prefs().getString("jobs", "[]"))
        (0 until a.length()).map { i ->
            val o = a.getJSONObject(i)
            BackupJob(
                id = o.getString("id"), name = o.getString("name"), source = o.getString("src"), connId = o.optString("conn"),
                targetPath = o.getString("dst"),
                repeat = runCatching { Repeat.valueOf(o.getString("rep")) }.getOrDefault(Repeat.DAILY),
                hour = o.optInt("h", 2), day = o.optInt("d", java.util.Calendar.SUNDAY),
                mode = runCatching { BackupMode.valueOf(o.getString("mode")) }.getOrDefault(BackupMode.COPY_NEW),
                keepDays = o.optInt("keep", 30), wifiOnly = o.optBoolean("wifi", true), chargingOnly = o.optBoolean("chg"),
                batteryMin = o.optBoolean("bat", true), enabled = o.optBoolean("on", true), lastRun = o.optLong("last"),
                lastCopied = o.optInt("ln"), lastBytes = o.optLong("lb"), lastError = o.optString("le").ifEmpty { null },
                minute = o.optInt("m", 0),
                disk = DiskRef(o.optString("du"), o.optLong("ds"), o.optString("dm"), o.optString("dl")),
                diskRel = o.optString("dr"), missed = o.optBoolean("miss"),
            )
        }
    }.getOrDefault(emptyList())

    private fun loadRuns(): List<BackupRun> = runCatching {
        val a = JSONArray(prefs().getString("runs", "[]"))
        (0 until a.length()).map { i ->
            val o = a.getJSONObject(i)
            BackupRun(o.getString("job"), o.getString("name"), o.getLong("t"), o.getInt("n"), o.getLong("b"), o.optString("e").ifEmpty { null })
        }
    }.getOrDefault(emptyList())

    // ---------- Vilka filer som är kopierade ----------

    private fun stateFile(id: String) = File(File(ctx.filesDir, "backup"), "$id.txt")

    fun loadState(id: String): MutableMap<String, String> {
        val f = stateFile(id)
        val m = HashMap<String, String>()
        if (f.isFile) f.forEachLine { l -> val i = l.lastIndexOf('\t'); if (i > 0) m[l.substring(0, i)] = l.substring(i + 1) }
        return m
    }

    fun saveState(id: String, state: Map<String, String>) {
        val f = stateFile(id)
        f.parentFile?.mkdirs()
        val tmp = File(f.parentFile, "$id.tmp")
        tmp.bufferedWriter().use { w -> state.forEach { (k, v) -> w.write(k); w.write("\t"); w.write(v); w.write("\n") } }
        if (!tmp.renameTo(f)) { f.delete(); tmp.renameTo(f) }
    }

    /** Glömmer vilka filer som kopierats, t.ex. när målet ändras. */
    fun resetState(id: String) { stateFile(id).delete() }
}
