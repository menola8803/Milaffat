package app.milaffat.ui.vault

import android.app.Application
import android.os.Environment
import androidx.annotation.StringRes
import androidx.lifecycle.AndroidViewModel
import androidx.lifecycle.viewModelScope
import app.milaffat.R
import app.milaffat.fs.Vault
import app.milaffat.fs.VaultItem
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.MutableSharedFlow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharedFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.io.File

enum class VaultMode { SETUP, LOCKED, OPEN }

data class VaultUi(
    val mode: VaultMode = VaultMode.SETUP,
    val items: List<VaultItem> = emptyList(),
    val busy: Boolean = false,
    val progress: Float = 0f,
    val busyName: String = "",
    val wrongPassword: Boolean = false,
    /** Filer som väntar på att flyttas in. */
    val pending: List<String> = emptyList(),
)

data class VaultMessage(val res: Int, val args: List<Any> = emptyList(), val count: Int? = null)

class VaultViewModel(app: Application) : AndroidViewModel(app) {

    private val vault = Vault(File(app.filesDir, "valv"))
    private val openDir = File(app.cacheDir, "valv-oppnad")

    private val _ui = MutableStateFlow(VaultUi())
    val ui: StateFlow<VaultUi> = _ui.asStateFlow()
    private val _messages = MutableSharedFlow<VaultMessage>(extraBufferCapacity = 4)
    val messages: SharedFlow<VaultMessage> = _messages

    init { refresh() }

    private fun msg(@StringRes res: Int, vararg args: Any) { _messages.tryEmit(VaultMessage(res, args.toList())) }

    private fun refresh() {
        _ui.update {
            it.copy(
                mode = when { !vault.exists -> VaultMode.SETUP; !vault.unlocked -> VaultMode.LOCKED; else -> VaultMode.OPEN },
                items = if (vault.unlocked) vault.items() else emptyList(),
            )
        }
    }

    /** Filer som ska flyttas in när valvet är upplåst. */
    fun setPending(paths: List<String>) = _ui.update { it.copy(pending = paths) }
    fun clearPending() = _ui.update { it.copy(pending = emptyList()) }

    private fun work(block: suspend () -> Unit) {
        if (_ui.value.busy) return
        _ui.update { it.copy(busy = true, progress = 0f, busyName = "") }
        viewModelScope.launch {
            try {
                withContext(Dispatchers.IO) { block() }
            } catch (e: Exception) {
                msg(R.string.operation_failed, e.message ?: e.javaClass.simpleName)
            } finally {
                _ui.update { it.copy(busy = false) }
                refresh()
            }
        }
    }

    fun create(password: CharArray) = work {
        try { vault.create(password) } finally { password.fill(' ') }
    }

    fun unlock(password: CharArray) = work {
        val ok = try { vault.unlock(password) } finally { password.fill(' ') }
        _ui.update { it.copy(wrongPassword = !ok) }
    }

    fun unlockWithKey(key: ByteArray) = work {
        val ok = try { vault.unlockWithKey(key) } finally { key.fill(0) }
        _ui.update { it.copy(wrongPassword = !ok) }
    }

    fun masterKey(): ByteArray? = runCatching { vault.masterKey() }.getOrNull()

    fun lock() {
        if (_ui.value.busy) return
        vault.lock()
        _ui.update { it.copy(wrongPassword = false) }
        refresh()
    }

    /** Låser och tar bort filer som öppnats för visning. */
    fun close() {
        lock()
        openDir.deleteRecursively()
    }

    fun movePending() {
        val paths = _ui.value.pending
        clearPending()
        if (paths.isEmpty()) return
        work {
            var n = 0
            for (p in paths) {
                val f = File(p)
                if (!f.exists()) continue
                n += vault.add(f, move = true) { name, done, total ->
                    _ui.update { it.copy(busyName = name, progress = if (total > 0) done.toFloat() / total else 0f) }
                }.size
            }
            _messages.tryEmit(VaultMessage(R.plurals.vault_added, listOf(n), count = n))
        }
    }

    /** Avkrypterar till en tillfällig fil för visning och ger tillbaka sökvägen. */
    fun open(item: VaultItem, onReady: (String) -> Unit) = work {
        openDir.deleteRecursively()
        val out = File(File(openDir, item.id), item.fileName)
        _ui.update { it.copy(busyName = item.fileName) }
        vault.decryptTo(item, out) { n ->
            _ui.update { it.copy(progress = if (item.size > 0) n.toFloat() / item.size else 0f) }
        }
        withContext(Dispatchers.Main) { onReady(out.absolutePath) }
    }

    /** Mappen dit en fil läggs tillbaka: där den låg förut, annars Hämtade filer. */
    private fun restoreDir(item: VaultItem): File {
        val depth = item.name.count { it == '/' }
        var base: File? = File(item.origin).parentFile
        repeat(depth) { base = base?.parentFile }
        val b = base
        if (b != null && (b.isDirectory || b.mkdirs()) && b.canWrite()) return b
        return Environment.getExternalStoragePublicDirectory(Environment.DIRECTORY_DOWNLOADS)
    }

    fun restore(item: VaultItem) = work {
        _ui.update { it.copy(busyName = item.fileName) }
        val out = vault.restore(item, restoreDir(item)) { n ->
            _ui.update { it.copy(progress = if (item.size > 0) n.toFloat() / item.size else 0f) }
        }
        msg(R.string.vault_restored, out.parent ?: "")
    }

    fun delete(item: VaultItem) = work {
        vault.delete(item)
        msg(R.string.vault_deleted, item.fileName)
    }

    fun changePassword(old: CharArray, new: CharArray) = work {
        val ok = try { vault.changePassword(old, new) } finally { old.fill(' '); new.fill(' ') }
        msg(if (ok) R.string.vault_pw_changed else R.string.vault_wrong)
    }

    override fun onCleared() {
        vault.lock()
    }
}
