package app.milaffat.media

import android.content.ComponentName
import android.content.Context
import android.net.Uri
import androidx.core.content.ContextCompat
import androidx.media3.common.MediaItem
import androidx.media3.common.MediaMetadata
import androidx.media3.session.MediaController
import androidx.media3.session.SessionToken
import app.milaffat.data.Settings
import app.milaffat.fs.FileOps
import com.google.common.util.concurrent.ListenableFuture
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import java.io.File

object MediaFormats {
    val audio = setOf("mp3", "flac", "ogg", "oga", "wav", "m4a", "aac", "opus", "amr", "mid", "midi", "wma", "3ga", "mka")
    val video = setOf("mp4", "mkv", "webm", "3gp", "mov", "m4v", "ts", "avi", "mpg", "mpeg", "wmv", "flv")

    fun mediaItem(path: String): MediaItem {
        val f = File(path)
        return MediaItem.Builder()
            .setMediaId(path)
            .setUri(Uri.fromFile(f))
            .setMediaMetadata(MediaMetadata.Builder().setTitle(f.nameWithoutExtension).setDisplayTitle(f.name).build())
            .build()
    }

    /** Alla filer i samma mapp med någon av ändelserna, sorterade som i appen. */
    fun siblings(path: String, extensions: Set<String>): List<String> {
        val dir = File(path).parent ?: return listOf(path)
        return FileOps.list(dir, Settings.state.value)
            .filter { !it.isDir && it.extension in extensions }
            .map { it.path }
            .ifEmpty { listOf(path) }
    }
}

/** Kopplar appen till PlaybackService via en MediaController. */
object AudioPlayer {
    private var future: ListenableFuture<MediaController>? = null
    private val _controller = MutableStateFlow<MediaController?>(null)
    val controller: StateFlow<MediaController?> = _controller.asStateFlow()
    private val pending = ArrayList<(MediaController) -> Unit>()

    fun connect(context: Context) {
        if (future != null) return
        val app = context.applicationContext
        val token = SessionToken(app, ComponentName(app, PlaybackService::class.java))
        val f = MediaController.Builder(app, token).buildAsync()
        future = f
        f.addListener({
            val c = runCatching { f.get() }.getOrNull()
            if (c == null) {
                future = null
                return@addListener
            }
            _controller.value = c
            pending.forEach { it(c) }
            pending.clear()
        }, ContextCompat.getMainExecutor(app))
    }

    private fun withController(context: Context, action: (MediaController) -> Unit) {
        val c = _controller.value
        if (c != null) action(c) else {
            pending += action
            connect(context)
        }
    }

    /** Spelar [path] och lägger resten av ljudfilerna i mappen i kön. */
    fun playFolder(context: Context, path: String, playlist: List<String>) {
        withController(context) { c ->
            val start = playlist.indexOf(path).coerceAtLeast(0)
            c.setMediaItems(playlist.map { MediaFormats.mediaItem(it) }, start, 0L)
            c.prepare()
            c.play()
        }
    }

    private val main = android.os.Handler(android.os.Looper.getMainLooper())

    /** MediaController får bara användas från huvudtråden. */
    private fun onMain(block: () -> Unit) {
        if (android.os.Looper.myLooper() == android.os.Looper.getMainLooper()) block() else main.post(block)
    }

    fun pause() = onMain { _controller.value?.pause() }

    fun close() = onMain {
        _controller.value?.run {
            stop()
            clearMediaItems()
        }
    }
}
