package app.milaffat.widget

import android.app.PendingIntent
import android.appwidget.AppWidgetManager
import android.appwidget.AppWidgetProvider
import android.content.ComponentName
import android.content.Context
import android.content.Intent
import android.os.Environment
import android.widget.RemoteViews
import app.milaffat.MainActivity
import app.milaffat.R
import app.milaffat.fs.Storage
import app.milaffat.net.ConnStore
import app.milaffat.ui.files.Format
import app.milaffat.wifi.WifiServer
import app.milaffat.wifi.WifiServerService
import java.io.File

/** Vad appen ska öppna när man trycker i en widget. */
object WidgetOpen {
    const val EXTRA = "app.milaffat.OPEN"
    const val VAULT = "vault"
    const val NETWORK = "network"
    const val STORAGE = "storage"
    const val WIFI = "wifi"
    fun path(p: String) = "path:$p"

    fun intent(ctx: Context, what: String, code: Int): PendingIntent {
        val i = Intent(ctx, MainActivity::class.java)
            .setAction("app.milaffat.WIDGET.$code")
            .putExtra(EXTRA, what)
            .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_SINGLE_TOP)
        return PendingIntent.getActivity(ctx, code, i, PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT)
    }
}

object Widgets {
    /** Ritar om alla widgetar, t.ex. när WiFi-servern startar eller stoppar. */
    fun refresh(ctx: Context) {
        val wm = AppWidgetManager.getInstance(ctx) ?: return
        listOf(
            FavoritesWidget::class.java to ::favorites,
            StorageWidget::class.java to ::storage,
            WifiWidget::class.java to ::wifi,
        ).forEach { (cls, build) ->
            val ids = runCatching { wm.getAppWidgetIds(ComponentName(ctx, cls)) }.getOrNull() ?: return@forEach
            for (id in ids) runCatching { wm.updateAppWidget(id, build(ctx)) }
        }
    }

    fun favorites(ctx: Context): RemoteViews {
        val v = RemoteViews(ctx.packageName, R.layout.widget_favorites)
        val root = Environment.getExternalStorageDirectory()
        fun folder(name: String) = File(root, name).path
        v.setOnClickPendingIntent(R.id.wg_open, WidgetOpen.intent(ctx, "", 100))
        v.setOnClickPendingIntent(R.id.fav_1, WidgetOpen.intent(ctx, WidgetOpen.path(folder("DCIM")), 101))
        v.setOnClickPendingIntent(R.id.fav_2, WidgetOpen.intent(ctx, WidgetOpen.path(folder(Environment.DIRECTORY_DOWNLOADS)), 102))
        v.setOnClickPendingIntent(R.id.fav_3, WidgetOpen.intent(ctx, WidgetOpen.path(folder(Environment.DIRECTORY_DOCUMENTS)), 103))
        // Första sparade servern får sitt namn på knappen
        ConnStore.conns.value.firstOrNull()?.let { v.setTextViewText(R.id.fav_4_label, it.name) }
        v.setOnClickPendingIntent(R.id.fav_4, WidgetOpen.intent(ctx, WidgetOpen.NETWORK, 104))
        v.setOnClickPendingIntent(R.id.fav_5, WidgetOpen.intent(ctx, WidgetOpen.path(folder(Environment.DIRECTORY_MUSIC)), 105))
        v.setOnClickPendingIntent(R.id.fav_6, WidgetOpen.intent(ctx, WidgetOpen.VAULT, 106))
        return v
    }

    fun storage(ctx: Context): RemoteViews {
        val v = RemoteViews(ctx.packageName, R.layout.widget_storage)
        val r = Storage.roots(ctx).firstOrNull()
        val total = r?.total ?: 0L
        val free = r?.free ?: 0L
        v.setTextViewText(R.id.wg_free, ctx.getString(R.string.wg_free, Format.size(ctx, free)))
        v.setTextViewText(R.id.wg_total, ctx.getString(R.string.wg_of, Format.size(ctx, total)))
        v.setProgressBar(R.id.wg_bar, 1000, if (total > 0) ((total - free) * 1000 / total).toInt() else 0, false)
        v.setOnClickPendingIntent(R.id.wg_root, WidgetOpen.intent(ctx, WidgetOpen.STORAGE, 110))
        return v
    }

    fun wifi(ctx: Context): RemoteViews {
        val v = RemoteViews(ctx.packageName, R.layout.widget_wifi)
        val st = WifiServer.state.value
        v.setImageViewResource(R.id.wg_toggle, if (st.running) R.drawable.wg_toggle_on else R.drawable.wg_toggle_off)
        v.setTextViewText(
            R.id.wg_addr,
            if (st.running) (st.url ?: "").removePrefix("http://") + " · PIN " + st.pin else ctx.getString(R.string.wg_wifi_off),
        )
        val toggle = Intent(ctx, WifiServerService::class.java)
            .setAction(if (st.running) WifiServerService.ACTION_STOP else WifiServerService.ACTION_START)
        val pi = PendingIntent.getForegroundService(ctx, 120, toggle, PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT)
        v.setOnClickPendingIntent(R.id.wg_toggle, pi)
        v.setOnClickPendingIntent(R.id.wg_root, WidgetOpen.intent(ctx, WidgetOpen.WIFI, 121))
        return v
    }
}

abstract class BaseWidget(private val build: (Context) -> RemoteViews) : AppWidgetProvider() {
    override fun onUpdate(context: Context, manager: AppWidgetManager, ids: IntArray) {
        for (id in ids) manager.updateAppWidget(id, build(context))
    }
}

class FavoritesWidget : BaseWidget(Widgets::favorites)
class StorageWidget : BaseWidget(Widgets::storage)
class WifiWidget : BaseWidget(Widgets::wifi)
