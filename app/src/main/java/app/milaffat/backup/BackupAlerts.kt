package app.milaffat.backup

import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import androidx.core.app.NotificationCompat
import app.milaffat.MainActivity
import app.milaffat.R

/** Notiser om backup: disken saknas, fel disk, eller disken är tillbaka. */
object BackupAlerts {
    private const val CHANNEL = "backup_alerts"
    const val ACTION_RUN = "app.milaffat.action.RUN_BACKUP"
    const val EXTRA_JOB = "job"

    private fun channel(ctx: Context): NotificationManager {
        val nm = ctx.getSystemService(NotificationManager::class.java)
        nm.createNotificationChannel(NotificationChannel(CHANNEL, ctx.getString(R.string.bk_alerts), NotificationManager.IMPORTANCE_DEFAULT))
        return nm
    }

    private fun idFor(job: BackupJob) = 5000 + (job.id.hashCode() and 0xfff)

    private fun openApp(ctx: Context): PendingIntent = PendingIntent.getActivity(
        ctx, 0, Intent(ctx, MainActivity::class.java).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK), PendingIntent.FLAG_IMMUTABLE,
    )

    fun diskProblem(ctx: Context, job: BackupJob, text: String) = runCatching {
        channel(ctx).notify(
            idFor(job),
            NotificationCompat.Builder(ctx, CHANNEL)
                .setSmallIcon(android.R.drawable.stat_notify_error)
                .setContentTitle(ctx.getString(R.string.bk_not_run, job.name))
                .setContentText(text)
                .setStyle(NotificationCompat.BigTextStyle().bigText(text))
                .setContentIntent(openApp(ctx))
                .setAutoCancel(true)
                .build(),
        )
    }

    /** Disken är inkopplad igen: fråga om backupen ska köras nu. */
    fun diskBack(ctx: Context, job: BackupJob) = runCatching {
        val run = PendingIntent.getBroadcast(
            ctx, idFor(job),
            Intent(ctx, BackupRunReceiver::class.java).setAction(ACTION_RUN).putExtra(EXTRA_JOB, job.id),
            PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT,
        )
        channel(ctx).notify(
            idFor(job),
            NotificationCompat.Builder(ctx, CHANNEL)
                .setSmallIcon(android.R.drawable.stat_notify_sync)
                .setContentTitle(ctx.getString(R.string.bk_disk_back, job.disk.label))
                .setContentText(ctx.getString(R.string.bk_run_missed, job.name))
                .addAction(0, ctx.getString(R.string.bk_run_now), run)
                .setContentIntent(openApp(ctx))
                .setAutoCancel(true)
                .build(),
        )
    }

    fun cancel(ctx: Context, job: BackupJob) = runCatching { channel(ctx).cancel(idFor(job)) }

    /** Jobb som missade en körning och vars disk nu sitter i. */
    fun jobsWaiting(ctx: Context): List<BackupJob> =
        BackupStore.jobs.value.filter { it.onDisk && it.missed && Disks.match(ctx, it.disk) is DiskMatch.Found }

    /** Anropas när en disk kopplas in. */
    fun onDiskMounted(ctx: Context) = jobsWaiting(ctx).forEach { diskBack(ctx, it) }
}

/** Tar emot "disk inkopplad" från systemet. */
class DiskReceiver : BroadcastReceiver() {
    override fun onReceive(ctx: Context, intent: Intent) {
        if (intent.action == Intent.ACTION_MEDIA_MOUNTED) BackupAlerts.onDiskMounted(ctx)
    }
}

/** "Kör nu" från notisen (bara inifrån appen). */
class BackupRunReceiver : BroadcastReceiver() {
    override fun onReceive(ctx: Context, intent: Intent) {
        if (intent.action != BackupAlerts.ACTION_RUN) return
        val job = BackupStore.get(intent.getStringExtra(BackupAlerts.EXTRA_JOB) ?: return) ?: return
        BackupAlerts.cancel(ctx, job)
        Backups.runManual(ctx, job)
    }
}
