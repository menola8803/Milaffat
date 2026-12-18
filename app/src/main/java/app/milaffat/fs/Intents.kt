package app.milaffat.fs

import android.content.ActivityNotFoundException
import android.content.ClipData
import android.content.Context
import android.content.Intent
import android.net.Uri
import android.webkit.MimeTypeMap
import android.widget.Toast
import androidx.core.content.FileProvider
import app.milaffat.R
import java.io.File

object Intents {
    fun uriFor(context: Context, file: File): Uri =
        FileProvider.getUriForFile(context, context.packageName + ".files", file)

    fun mimeOf(file: File): String {
        val ext = file.extension.lowercase()
        if (ext == "apk") return "application/vnd.android.package-archive"
        return MimeTypeMap.getSingleton().getMimeTypeFromExtension(ext) ?: "*/*"
    }

    fun open(context: Context, file: File, chooser: Boolean = false) {
        // Vald app för filtypen (Inställningar → Öppna filer med)
        if (!chooser) {
            val c = OpenWith.get(file.extension)
            if (c is OpenWithChoice.App && OpenWith.installed(context, c.app) && OpenWith.launch(context, file, c.app)) return
        }
        val uri = uriFor(context, file)
        val intent = Intent(Intent.ACTION_VIEW).apply {
            setDataAndType(uri, mimeOf(file))
            addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION or Intent.FLAG_GRANT_WRITE_URI_PERMISSION)
        }
        // Milaffats egen mottagare ska inte visas när Milaffat själv lämnar över filen till en annan app
        val self = android.content.ComponentName(context, app.milaffat.ReceiveActivity::class.java)
        val resolved = intent.resolveActivity(context.packageManager)
        if (resolved == null && !chooser) {
            Toast.makeText(context, R.string.no_app, Toast.LENGTH_SHORT).show()
            return
        }
        // Flera appar utan standardval visar Androids egen fråga ("android"): använd vår lista utan Milaffat
        val useChooser = chooser || resolved == null || resolved.packageName == context.packageName || resolved.packageName == "android"
        try {
            context.startActivity(
                if (useChooser) Intent.createChooser(intent, context.getString(R.string.action_open_with))
                    .putExtra(Intent.EXTRA_EXCLUDE_COMPONENTS, arrayOf(self))
                else intent
            )
        } catch (e: ActivityNotFoundException) {
            Toast.makeText(context, R.string.no_app, Toast.LENGTH_SHORT).show()
        }
    }

    fun share(context: Context, files: List<File>) {
        val list = files.filter { it.isFile }
        if (list.isEmpty()) {
            Toast.makeText(context, R.string.select_first, Toast.LENGTH_SHORT).show()
            return
        }
        val uris = ArrayList(list.map { uriFor(context, it) })
        val mimes = list.map { mimeOf(it) }.distinct()
        val type = if (mimes.size == 1) mimes[0] else "*/*"
        val intent = if (uris.size == 1) {
            Intent(Intent.ACTION_SEND).putExtra(Intent.EXTRA_STREAM, uris[0])
        } else {
            Intent(Intent.ACTION_SEND_MULTIPLE).putParcelableArrayListExtra(Intent.EXTRA_STREAM, uris)
        }
        intent.type = type
        intent.clipData = ClipData.newUri(context.contentResolver, list[0].name, uris[0]).also { cd ->
            uris.drop(1).forEach { cd.addItem(ClipData.Item(it)) }
        }
        intent.addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
        try {
            context.startActivity(
                Intent.createChooser(intent, context.getString(R.string.action_share))
                    .putExtra(Intent.EXTRA_EXCLUDE_COMPONENTS, arrayOf(android.content.ComponentName(context, app.milaffat.ReceiveActivity::class.java))),
            )
        } catch (e: ActivityNotFoundException) {
            Toast.makeText(context, R.string.no_app, Toast.LENGTH_SHORT).show()
        }
    }
}
