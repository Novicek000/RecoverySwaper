package io.github.novicek000.recoveryswaper

import android.Manifest
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.os.Build
import android.util.Log
import androidx.core.app.NotificationCompat
import androidx.core.app.NotificationManagerCompat
import androidx.core.content.ContextCompat
import androidx.work.Constraints
import androidx.work.CoroutineWorker
import androidx.work.ExistingPeriodicWorkPolicy
import androidx.work.NetworkType
import androidx.work.PeriodicWorkRequestBuilder
import androidx.work.WorkManager
import androidx.work.WorkerParameters
import io.github.novicek000.recoveryswaper.core.ProcessShell
import io.github.novicek000.recoveryswaper.core.Release
import io.github.novicek000.recoveryswaper.core.Updates
import java.io.IOException
import java.util.concurrent.TimeUnit
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext

class UpdateWorker(context: Context, params: WorkerParameters) : CoroutineWorker(context, params) {

    override suspend fun doWork(): Result {
        val release = try {
            withContext(Dispatchers.IO) { Updates.check(BuildConfig.VERSION_NAME) }
        } catch (_: IOException) {
            return Result.retry()
        }
        val prefs = Prefs(applicationContext)
        val isNews = release != null && release != prefs.update
        prefs.update = release
        if (release == null) return Result.success()
        // Without the first backup, root may not have been granted yet; do not ask for it out of the blue.
        if (prefs.firstBackupDone) {
            if (AppUse.inUse) return Result.retry()
            val shell = ProcessShell()
            try {
                jobLock.withLock {
                    if (AppUse.inUse) return Result.retry()
                    SelfUpdate(applicationContext, shell).install(release, reopen = false)
                }
                return Result.success()
            } catch (e: IOException) {
                Log.w("UpdateWorker", "could not install ${release.version}", e)
            } finally {
                shell.close()
            }
        }
        if (isNews || runAttemptCount > 0) notify(release)
        return Result.success()
    }

    private fun notify(release: Release) {
        // Below Android 13 only activities follow the in-app language by themselves.
        val context = ContextCompat.getContextForLanguage(applicationContext)
        if (Build.VERSION.SDK_INT >= 33 &&
            ContextCompat.checkSelfPermission(context, Manifest.permission.POST_NOTIFICATIONS) != PackageManager.PERMISSION_GRANTED
        ) {
            return
        }
        val manager = NotificationManagerCompat.from(context)
        manager.createNotificationChannel(
            NotificationChannel(CHANNEL, context.getString(R.string.updates), NotificationManager.IMPORTANCE_DEFAULT),
        )
        val open = PendingIntent.getActivity(
            context, 0, Intent(context, MainActivity::class.java),
            PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT,
        )
        manager.notify(
            1,
            NotificationCompat.Builder(context, CHANNEL)
                .setSmallIcon(R.drawable.ic_update)
                .setContentTitle(context.getString(R.string.update_available, release.version))
                .setContentText(context.getString(R.string.update_tap))
                .setContentIntent(open)
                .setAutoCancel(true)
                .build(),
        )
    }

    companion object {
        private const val CHANNEL = "updates"
        private const val WORK = "weekly-update-check"

        fun schedule(context: Context, enabled: Boolean) {
            val manager = WorkManager.getInstance(context)
            if (!enabled) {
                manager.cancelUniqueWork(WORK)
                return
            }
            val request = PeriodicWorkRequestBuilder<UpdateWorker>(7, TimeUnit.DAYS)
                .setConstraints(Constraints.Builder().setRequiredNetworkType(NetworkType.CONNECTED).build())
                .build()
            manager.enqueueUniquePeriodicWork(WORK, ExistingPeriodicWorkPolicy.KEEP, request)
        }
    }
}
