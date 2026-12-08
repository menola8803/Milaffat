package app.milaffat.ui.net

import android.app.Application
import android.net.Uri
import android.os.Environment
import android.provider.OpenableColumns
import androidx.lifecycle.AndroidViewModel
import androidx.lifecycle.viewModelScope
import app.milaffat.R
import app.milaffat.fs.FileOps
import app.milaffat.net.ConnStore
import app.milaffat.net.RemoteConn
import app.milaffat.net.RemoteEntry
import app.milaffat.net.RemoteFs
import app.milaffat.net.RemotePath
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.MutableSharedFlow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharedFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import java.io.File

data class RemoteUi(
    val conn: RemoteConn? = null,
    val path: String = "",
    val entries: List<RemoteEntry> = emptyList(),
    val connecting: String? = null,
    val busy: Boolean = false,
)

class NetworkViewModel(app: Application) : AndroidViewModel(app) {
    private val ctx get() = getApplication<Application>()
    private var fs: RemoteFs? = null
    private val lock = Mutex()

    private val _ui = MutableStateFlow(RemoteUi())
    val ui: StateFlow<RemoteUi> = _ui

    private val _messages = MutableSharedFlow<String>(extraBufferCapacity = 8)
    val messages: SharedFlow<String> = _messages

    /** Google Drive vill att användaren godkänner i en ruta innan anslutningen öppnas. */
    data class Consent(val intent: android.app.PendingIntent, val conn: RemoteConn)
    private val _consent = MutableSharedFlow<Consent>(extraBufferCapacity = 1)
    val consent: SharedFlow<Consent> = _consent

    private fun say(res: Int, vararg args: Any) { _messages.tryEmit(ctx.getString(res, *args)) }

    private fun reason(e: Throwable): String =
        (e.message ?: e.cause?.message ?: e.javaClass.simpleName).lineSequence().first().take(160)

    /** Ansluter med en sparad (eller ny) anslutning och öppnar dess rot. */
    fun open(conn: RemoteConn) {
        if (_ui.value.connecting != null) return
        _ui.value = _ui.value.copy(connecting = conn.id)
        viewModelScope.launch {
            val result = withContext(Dispatchers.IO) {
                lock.withLock {
                    runCatching { fs?.close() }
                    fs = null
                    runCatching {
                        var c = conn
                        val f = RemoteFs.connect(conn) { fp -> c = c.copy(hostKey = fp) }
                        if (c.hostKey != conn.hostKey && ConnStore.get(c.id) != null) ConnStore.save(c)
                        fs = f
                        c to sorted(f.list(""))
                    }
                }
            }
            result.onSuccess { (c, list) ->
                _ui.value = RemoteUi(conn = c, path = "", entries = list)
            }.onFailure {
                _ui.value = _ui.value.copy(connecting = null)
                val need = generateSequence(it) { e -> e.cause }.filterIsInstance<app.milaffat.net.DriveAuth.ConsentNeeded>().firstOrNull()
                if (need != null) _consent.tryEmit(Consent(need.intent, conn)) else say(R.string.net_error, reason(it))
            }
        }
    }

    /** Provar en anslutning utan att öppna den. Returnerar null om det gick bra, annars felet. */
    suspend fun test(conn: RemoteConn): String? = withContext(Dispatchers.IO) {
        runCatching { RemoteFs.connect(conn).use { it.list("") } }.exceptionOrNull()?.let { reason(it) }
    }

    fun cd(path: String) = run(reload = path)

    /** Gå upp en nivå. Returnerar false om vi redan är i roten. */
    fun up(): Boolean {
        val s = _ui.value
        if (s.conn == null || s.path.isEmpty()) return false
        cd(RemotePath.parent(s.path))
        return true
    }

    fun refresh() = run(reload = _ui.value.path)

    fun disconnect() {
        viewModelScope.launch(Dispatchers.IO) { lock.withLock { runCatching { fs?.close() }; fs = null } }
        _ui.value = RemoteUi()
    }

    fun mkdir(name: String) {
        if (!RemotePath.isSafeName(name)) return
        val target = RemotePath.join(_ui.value.path, name)
        run(reload = _ui.value.path) { it.mkdir(target) }
    }

    fun delete(e: RemoteEntry) = run(reload = _ui.value.path) { it.delete(e.path, e.isDir) }

    /** Laddar ner till Download/Milaffat. */
    fun download(e: RemoteEntry) {
        val dir = File(Environment.getExternalStoragePublicDirectory(Environment.DIRECTORY_DOWNLOADS), "Milaffat")
        run(reload = null, done = { say(R.string.net_downloaded) }) { f ->
            dir.mkdirs()
            val target = FileOps.uniqueTarget(dir, e.name)
            try {
                f.download(e.path, target)
            } catch (t: Throwable) {
                target.delete()
                throw t
            }
        }
    }

    /** Hämtar filen till cachen och lämnar sökvägen för att öppna den i appen. */
    fun fetchToOpen(e: RemoteEntry, onReady: (String) -> Unit) {
        val id = _ui.value.conn?.id ?: return
        val dir = File(ctx.cacheDir, "remote/$id")
        val target = File(dir, RemotePath.name(e.path))
        run(reload = null, done = { onReady(target.absolutePath) }) { f ->
            dir.mkdirs()
            val tmp = File(dir, ".${target.name}.part")
            try {
                f.download(e.path, tmp)
                target.delete()
                tmp.renameTo(target)
            } finally {
                tmp.delete()
            }
        }
    }

    fun upload(uris: List<Uri>) {
        if (uris.isEmpty()) return
        val dirPath = _ui.value.path
        run(reload = dirPath, done = { say(R.string.net_uploaded, uris.size) }) { f ->
            val cr = ctx.contentResolver
            uris.forEach { uri ->
                var name = "fil"
                var size = -1L
                cr.query(uri, arrayOf(OpenableColumns.DISPLAY_NAME, OpenableColumns.SIZE), null, null, null)?.use { c ->
                    if (c.moveToFirst()) {
                        c.getString(0)?.let { name = it }
                        if (!c.isNull(1)) size = c.getLong(1)
                    }
                }
                name = name.replace('/', '_').replace('\\', '_')
                cr.openInputStream(uri)?.use { f.upload(it, size, RemotePath.join(dirPath, name)) }
            }
        }
    }

    /** Kör en åtgärd mot servern och läser om mappen [reload] efteråt. */
    private fun run(reload: String?, done: () -> Unit = {}, action: (RemoteFs) -> Unit = {}) {
        val f0 = fs ?: return
        _ui.value = _ui.value.copy(busy = true)
        viewModelScope.launch {
            val r = withContext(Dispatchers.IO) {
                lock.withLock {
                    val f = fs ?: f0
                    runCatching {
                        action(f)
                        reload?.let { sorted(f.list(it)) }
                    }
                }
            }
            r.onSuccess { list ->
                _ui.value = if (list != null) _ui.value.copy(path = RemotePath.clean(reload!!), entries = list, busy = false)
                else _ui.value.copy(busy = false)
                done()
            }.onFailure {
                _ui.value = _ui.value.copy(busy = false)
                say(R.string.net_failed, reason(it))
            }
        }
    }

    private fun sorted(list: List<RemoteEntry>) =
        list.sortedWith(compareBy<RemoteEntry>({ !it.isDir }, { it.name.lowercase() }))

    override fun onCleared() {
        val f = fs
        fs = null
        Thread { runCatching { f?.close() } }.start()
    }
}
