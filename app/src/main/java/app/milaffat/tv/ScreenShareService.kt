package app.milaffat.tv

import android.app.Activity
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.app.Service
import android.content.Context
import android.content.Intent
import android.content.pm.ServiceInfo
import android.graphics.Bitmap
import android.graphics.PixelFormat
import android.hardware.display.DisplayManager
import android.hardware.display.VirtualDisplay
import android.media.ImageReader
import android.media.projection.MediaProjection
import android.media.projection.MediaProjectionManager
import android.os.Build
import android.os.Handler
import android.os.HandlerThread
import android.os.IBinder
import android.util.DisplayMetrics
import android.view.WindowManager
import androidx.core.app.NotificationCompat
import androidx.core.app.ServiceCompat
import androidx.core.content.ContextCompat
import app.milaffat.MainActivity
import app.milaffat.R
import java.io.ByteArrayOutputStream
import kotlin.math.min
import kotlin.math.roundToInt

/** Fångar skärmen (efter att användaren tillåtit det) och lämnar JPEG-bilder till [ScreenShare]. */
class ScreenShareService : Service() {
    private var projection: MediaProjection? = null
    private var display: VirtualDisplay? = null
    private var reader: ImageReader? = null
    private var thread: HandlerThread? = null
    private var handler: Handler? = null
    @Volatile private var closed = false
    private var lastFrame = 0L

    override fun onBind(intent: Intent?): IBinder? = null

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        if (intent?.action == ACTION_STOP) {
            stopSelf()
            return START_NOT_STICKY
        }
        val nm = getSystemService(NotificationManager::class.java)
        nm.createNotificationChannel(NotificationChannel(CHANNEL, getString(R.string.share_title), NotificationManager.IMPORTANCE_LOW))
        val open = PendingIntent.getActivity(this, 0, Intent(this, MainActivity::class.java), PendingIntent.FLAG_IMMUTABLE)
        val stop = PendingIntent.getService(this, 1, Intent(this, ScreenShareService::class.java).setAction(ACTION_STOP), PendingIntent.FLAG_IMMUTABLE)
        val n = NotificationCompat.Builder(this, CHANNEL)
            .setSmallIcon(android.R.drawable.ic_menu_slideshow)
            .setContentTitle(getString(R.string.share_live))
            .setContentText(ScreenShare.state.value.url.orEmpty())
            .setContentIntent(open)
            .addAction(0, getString(R.string.share_stop), stop)
            .setOngoing(true)
            .build()
        // Måste vara förgrundstjänst innan skärmen får fångas
        ServiceCompat.startForeground(
            this, 43, n,
            if (Build.VERSION.SDK_INT >= 29) ServiceInfo.FOREGROUND_SERVICE_TYPE_MEDIA_PROJECTION else 0,
        )
        val code = intent?.getIntExtra(EXTRA_CODE, Activity.RESULT_CANCELED) ?: Activity.RESULT_CANCELED
        @Suppress("DEPRECATION")
        val data: Intent? = intent?.getParcelableExtra(EXTRA_DATA)
        if (code != Activity.RESULT_OK || data == null) {
            stopSelf()
            return START_NOT_STICKY
        }
        try {
            startCapture(code, data)
            ScreenShare.markStarted()
        } catch (e: Exception) {
            ScreenShare.setError(e.message ?: e.javaClass.simpleName)
            stopSelf()
        }
        return START_NOT_STICKY
    }

    private fun startCapture(code: Int, data: Intent) {
        val mpm = getSystemService(MediaProjectionManager::class.java)
        val p = mpm.getMediaProjection(code, data) ?: throw IllegalStateException("Ingen skärmbild")
        projection = p
        val t = HandlerThread("skarm").also { it.start() }
        thread = t
        val handler = Handler(t.looper)
        this.handler = handler
        p.registerCallback(object : MediaProjection.Callback() {
            override fun onStop() { stopSelf() }
        }, handler)

        val metrics = DisplayMetrics()
        @Suppress("DEPRECATION")
        (getSystemService(Context.WINDOW_SERVICE) as WindowManager).defaultDisplay.getRealMetrics(metrics)
        val q = ScreenShare.state.value.quality
        val short = min(metrics.widthPixels, metrics.heightPixels)
        val scale = min(1f, q.shortSide.toFloat() / short)
        val w = (metrics.widthPixels * scale).roundToInt() / 2 * 2
        val h = (metrics.heightPixels * scale).roundToInt() / 2 * 2
        val r = ImageReader.newInstance(w, h, PixelFormat.RGBA_8888, 2)
        reader = r
        r.setOnImageAvailableListener({ ir ->
            if (closed) return@setOnImageAvailableListener
            val img = runCatching { ir.acquireLatestImage() }.getOrNull() ?: return@setOnImageAvailableListener
            try {
                val now = System.currentTimeMillis()
                if (now - lastFrame < 80 || ScreenShare.state.value.paused) return@setOnImageAvailableListener
                lastFrame = now
                val plane = img.planes[0]
                val rowPx = plane.rowStride / plane.pixelStride
                val bmp = Bitmap.createBitmap(rowPx, h, Bitmap.Config.ARGB_8888)
                bmp.copyPixelsFromBuffer(plane.buffer)
                val cropped = if (rowPx != w) Bitmap.createBitmap(bmp, 0, 0, w, h) else bmp
                val out = ByteArrayOutputStream(w * h / 8)
                cropped.compress(Bitmap.CompressFormat.JPEG, q.jpeg, out)
                if (cropped !== bmp) cropped.recycle()
                bmp.recycle()
                ScreenShare.publishFrame(out.toByteArray())
            } finally {
                img.close()
            }
        }, handler)
        display = p.createVirtualDisplay(
            "milaffat-skarm", w, h, metrics.densityDpi,
            DisplayManager.VIRTUAL_DISPLAY_FLAG_AUTO_MIRROR, r.surface, null, handler,
        )
    }

    override fun onDestroy() {
        closed = true
        // Stäng på bildtråden, så att ingen bild läses medan den stängs
        val release = {
            runCatching { display?.release() }
            runCatching { reader?.setOnImageAvailableListener(null, null) }
            runCatching { reader?.close() }
            runCatching { projection?.stop() }
        }
        val h = handler
        if (h != null && thread?.isAlive == true) {
            val done = java.util.concurrent.CountDownLatch(1)
            if (h.post { release(); done.countDown() }) done.await(2, java.util.concurrent.TimeUnit.SECONDS) else release()
        } else release()
        runCatching { thread?.quitSafely() }
        ScreenShare.stopAll()
        super.onDestroy()
    }

    companion object {
        private const val CHANNEL = "screen"
        private const val ACTION_STOP = "app.milaffat.STOP_SCREEN"
        private const val EXTRA_CODE = "code"
        private const val EXTRA_DATA = "data"

        fun start(context: Context, resultCode: Int, data: Intent) {
            ContextCompat.startForegroundService(
                context,
                Intent(context, ScreenShareService::class.java).putExtra(EXTRA_CODE, resultCode).putExtra(EXTRA_DATA, data),
            )
        }

        fun stop(context: Context) {
            context.stopService(Intent(context, ScreenShareService::class.java))
        }
    }
}
