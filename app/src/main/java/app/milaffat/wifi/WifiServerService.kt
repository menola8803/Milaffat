package app.milaffat.wifi

import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.app.Service
import android.content.Context
import android.content.Intent
import android.content.pm.ServiceInfo
import android.os.Build
import android.os.IBinder
import androidx.core.app.NotificationCompat
import androidx.core.app.ServiceCompat
import androidx.core.content.ContextCompat
import app.milaffat.MainActivity
import app.milaffat.R

/** Förgrundstjänst som håller WiFi-servern igång när appen ligger i bakgrunden. */
class WifiServerService : Service() {

    override fun onBind(intent: Intent?): IBinder? = null

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        if (intent?.action == ACTION_STOP) {
            WifiServer.stop()
            stopSelf()
            return START_NOT_STICKY
        }
        val nm = getSystemService(NotificationManager::class.java)
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
            nm.createNotificationChannel(
                NotificationChannel(CHANNEL, getString(R.string.wifi_title), NotificationManager.IMPORTANCE_LOW)
            )
        }
        WifiServer.start(applicationContext)
        val st = WifiServer.state.value
        if (!st.running) {
            stopSelf()
            return START_NOT_STICKY
        }
        val open = PendingIntent.getActivity(
            this, 0, Intent(this, MainActivity::class.java), PendingIntent.FLAG_IMMUTABLE,
        )
        val stop = PendingIntent.getService(
            this, 1, Intent(this, WifiServerService::class.java).setAction(ACTION_STOP), PendingIntent.FLAG_IMMUTABLE,
        )
        val notification = NotificationCompat.Builder(this, CHANNEL)
            .setSmallIcon(android.R.drawable.stat_sys_upload)
            .setContentTitle(getString(R.string.wifi_on))
            .setContentText(getString(R.string.wifi_notification, st.url ?: "") + " · PIN " + st.pin)
            .setContentIntent(open)
            .addAction(0, getString(R.string.wifi_stop), stop)
            .setOngoing(true)
            .build()
        ServiceCompat.startForeground(
            this, 42, notification,
            if (Build.VERSION.SDK_INT >= 34) ServiceInfo.FOREGROUND_SERVICE_TYPE_SPECIAL_USE else 0,
        )
        return START_NOT_STICKY
    }

    override fun onDestroy() {
        WifiServer.stop()
        super.onDestroy()
    }

    companion object {
        private const val CHANNEL = "wifi"
        const val ACTION_STOP = "app.milaffat.STOP_WIFI"
        const val ACTION_START = "app.milaffat.START_WIFI"

        fun start(context: Context) {
            ContextCompat.startForegroundService(context, Intent(context, WifiServerService::class.java))
        }

        fun stop(context: Context) {
            context.stopService(Intent(context, WifiServerService::class.java))
            WifiServer.stop()
        }
    }
}
