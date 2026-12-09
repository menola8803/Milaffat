package app.milaffat.backup

import android.app.NotificationChannel
import android.app.NotificationManager
import android.content.Context
import android.content.Intent
import android.content.IntentFilter
import android.content.pm.ServiceInfo
import android.os.BatteryManager
import android.os.Build
import androidx.core.app.NotificationCompat
import androidx.work.Constraints
import androidx.work.CoroutineWorker
import androidx.work.ExistingWorkPolicy
import androidx.work.ForegroundInfo
import androidx.work.NetworkType
import androidx.work.OneTimeWorkRequestBuilder
import androidx.work.WorkManager
import androidx.work.WorkerParameters
import androidx.work.workDataOf
import app.milaffat.R
import app.milaffat.net.ConnStore
import app.milaffat.net.RemoteFs
import java.io.File
import java.util.concurrent.TimeUnit

/** Kör ett backupjobb och planerar nästa körning. */
class BackupWorker(ctx: Context, params: WorkerParameters) : CoroutineWorker(ctx, params) {

    override suspend fun doWork(): Result {
        val id = inputData.getString(KEY_JOB) ?: return Result.failure()
        val manual = inputData.getBoolean(KEY_MANUAL, false)
        val job = BackupStore.get(id) ?: return Result.failure()
        if (!manual && !job.enabled) return Result.success()
        if (!manual && job.batteryMin && batteryLevel(applicationContext) in 0 until 30) {
            // För lite batteri: försök igen om en timme
            Backups.scheduleIn(applicationContext, job, TimeUnit.HOURS.toMillis(1))
            return Result.success()
        }
        runCatching { setForeground(foreground(job.name)) }
        val r = Backups.runNow(applicationContext, job)
        if (!manual) Backups.schedule(applicationContext, job)
        return if (r.error == null) Result.success() else Result.failure()
    }

    private fun foreground(name: String): ForegroundInfo {
        val nm = applicationContext.getSystemService(NotificationManager::class.java)
        nm.createNotificationChannel(NotificationChannel(CHANNEL, applicationContext.getString(R.string.bk_title), NotificationManager.IMPORTANCE_LOW))
        val n = NotificationCompat.Builder(applicationContext, CHANNEL)
            .setSmallIcon(android.R.drawable.stat_notify_sync)
            .setContentTitle(applicationContext.getString(R.string.bk_running, name))
            .setOngoing(true)
            .setProgress(0, 0, true)
            .build()
        return if (Build.VERSION.SDK_INT >= 29) ForegroundInfo(44, n, ServiceInfo.FOREGROUND_SERVICE_TYPE_DATA_SYNC) else ForegroundInfo(44, n)
    }

    override suspend fun getForegroundInfo(): ForegroundInfo = foreground(BackupStore.get(inputData.getString(KEY_JOB) ?: "")?.name ?: "")

    companion object {
        const val KEY_JOB = "job"
        const val KEY_MANUAL = "manual"
        private const val CHANNEL = "backup"

        fun batteryLevel(ctx: Context): Int {
            val i = ctx.registerReceiver(null, IntentFilter(Intent.ACTION_BATTERY_CHANGED)) ?: return -1
            val level = i.getIntExtra(BatteryManager.EXTRA_LEVEL, -1)
            val scale = i.getIntExtra(BatteryManager.EXTRA_SCALE, 100)
            return if (level < 0 || scale <= 0) -1 else level * 100 / scale
        }
    }
}

object Backups {
    private fun workName(id: String) = "backup-$id"

    /** Planerar nästa körning enligt schemat (eller tar bort planen). */
    fun schedule(ctx: Context, job: BackupJob) {
        val wm = WorkManager.getInstance(ctx)
        val next = Schedule.next(job, System.currentTimeMillis())
        if (!job.enabled || next == null) { wm.cancelUniqueWork(workName(job.id)); return }
        scheduleIn(ctx, job, next - System.currentTimeMillis())
    }

    fun scheduleIn(ctx: Context, job: BackupJob, delay: Long) {
        val c = Constraints.Builder()
            .setRequiredNetworkType(
                when {
                    job.wifiOnly && job.isRemote -> NetworkType.UNMETERED
                    job.isRemote -> NetworkType.CONNECTED
                    else -> NetworkType.NOT_REQUIRED
                },
            )
            .setRequiresCharging(job.chargingOnly)
            .build()
        val req = OneTimeWorkRequestBuilder<BackupWorker>()
            .setInitialDelay(delay.coerceAtLeast(0), TimeUnit.MILLISECONDS)
            .setConstraints(c)
            .setInputData(workDataOf(BackupWorker.KEY_JOB to job.id))
            .addTag("backup")
            .build()
        WorkManager.getInstance(ctx).enqueueUniqueWork(workName(job.id), ExistingWorkPolicy.REPLACE, req)
    }

    fun scheduleAll(ctx: Context) = BackupStore.jobs.value.forEach { schedule(ctx, it) }

    fun cancel(ctx: Context, id: String) = WorkManager.getInstance(ctx).cancelUniqueWork(workName(id))

    /** "Kör nu": utan villkor, och påverkar inte schemat. */
    fun runManual(ctx: Context, job: BackupJob) {
        val req = OneTimeWorkRequestBuilder<BackupWorker>()
            .setInputData(workDataOf(BackupWorker.KEY_JOB to job.id, BackupWorker.KEY_MANUAL to true))
            .addTag("backup")
            .build()
        WorkManager.getInstance(ctx).enqueueUniqueWork("backup-now-${job.id}", ExistingWorkPolicy.KEEP, req)
    }

    /** Mappen på telefonen eller på jobbets disk (där disken sitter just nu). */
    fun localTargetDir(ctx: Context, job: BackupJob): File {
        if (!job.onDisk) return File(job.targetPath)
        return when (val m = Disks.match(ctx, job.disk)) {
            is DiskMatch.Found -> File(m.disk.path, job.diskRel)
            is DiskMatch.Other -> throw DiskProblem(ctx.getString(R.string.bk_disk_other, m.disk.label, job.disk.label), other = m.disk)
            DiskMatch.Missing -> throw DiskProblem(ctx.getString(R.string.bk_disk_missing, job.disk.label), other = null)
        }
    }

    /** Disken saknas ([other] = null) eller en annan disk sitter i. */
    class DiskProblem(message: String, val other: Disk?) : java.io.IOException(message)

    /** Kör jobbet direkt i den här tråden och sparar resultatet. */
    suspend fun runNow(ctx: Context, job: BackupJob, progress: (String, Int, Int) -> Unit = { _, _, _ -> }): BackupResult {
        // Disken måste vara rätt disk innan något kopieras
        if (job.onDisk) {
            val problem = runCatching { localTargetDir(ctx, job) }.exceptionOrNull() as? DiskProblem
            if (problem != null) {
                val r = BackupResult(error = problem.message)
                BackupStore.record(job, r, missed = true)
                BackupAlerts.diskProblem(ctx, job, problem.message ?: "")
                return r
            }
        }
        BackupStore.setRunning(job.id, true)
        val state = BackupStore.loadState(job.id)
        val result = try {
            val target: BackupTarget = if (job.isRemote) {
                val conn = ConnStore.get(job.connId) ?: throw IllegalStateException(ctx.getString(R.string.bk_no_conn))
                RemoteTarget(RemoteFs.connect(conn), job.targetPath)
            } else {
                LocalTarget(localTargetDir(ctx, job), job.keepDays)
            }
            target.use { BackupEngine.run(File(job.source), it, state, job.mode == BackupMode.MIRROR, progress = progress) }
        } catch (e: kotlinx.coroutines.CancellationException) {
            throw e
        } catch (e: Exception) {
            BackupResult(error = e.message ?: e.javaClass.simpleName)
        } finally {
            BackupStore.saveState(job.id, state)
            BackupStore.setRunning(job.id, false)
        }
        BackupStore.record(job, result)
        return result
    }
}
