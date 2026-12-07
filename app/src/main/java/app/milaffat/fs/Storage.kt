package app.milaffat.fs

import android.content.Context
import android.os.Environment
import android.os.StatFs
import android.os.storage.StorageManager
import app.milaffat.R
import java.io.File

object Storage {
    /** Hittar intern lagring, SD-kort och USB-minnen. */
    fun roots(context: Context): List<StorageRoot> {
        val sm = context.getSystemService(StorageManager::class.java)
        val primary = Environment.getExternalStorageDirectory().absolutePath
        val dirs = context.getExternalFilesDirs(null).filterNotNull().mapNotNull { d ->
            val p = d.absolutePath
            val i = p.indexOf("/Android/data/")
            if (i <= 0) null else p.substring(0, i)
        }.toMutableList()
        if (primary !in dirs) dirs.add(0, primary)
        return dirs.distinct().map { path ->
            val f = File(path)
            val (total, free) = runCatching {
                val st = StatFs(path)
                st.totalBytes to st.availableBytes
            }.getOrDefault(0L to 0L)
            if (path == primary) {
                StorageRoot(path, context.getString(R.string.internal_storage), RootKind.INTERNAL, total, free)
            } else {
                val desc = runCatching { sm?.getStorageVolume(f)?.getDescription(context) }.getOrNull()
                val usb = desc?.contains("USB", ignoreCase = true) == true
                StorageRoot(
                    path,
                    desc ?: context.getString(if (usb) R.string.usb_storage else R.string.sd_card),
                    if (usb) RootKind.USB else RootKind.SD,
                    total, free,
                )
            }
        }
    }
}
