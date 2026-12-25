package com.akmovieverse.app.update

import android.Manifest
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.os.Build
import androidx.core.app.NotificationCompat
import androidx.core.app.NotificationManagerCompat
import androidx.core.content.ContextCompat
import androidx.work.CoroutineWorker
import androidx.work.ExistingPeriodicWorkPolicy
import androidx.work.NetworkType
import androidx.work.PeriodicWorkRequestBuilder
import androidx.work.WorkManager
import androidx.work.WorkerParameters
import androidx.work.Constraints
import com.akmovieverse.app.BuildConfig
import com.akmovieverse.app.MainActivity
import com.akmovieverse.app.R
import com.akmovieverse.app.network.DohClient
import com.akmovieverse.app.prefs.AppPreferences
import okhttp3.Request
import org.json.JSONObject
import java.util.concurrent.TimeUnit

/**
 * Periodic background worker that checks GitHub Releases for newer APK versions
 * and posts a system notification so users can update in-app without opening GitHub.
 */
class UpdateCheckWorker(
    appContext: Context,
    params: WorkerParameters
) : CoroutineWorker(appContext, params) {

    override suspend fun doWork(): Result {
        val prefs = AppPreferences(applicationContext)
        val client = DohClient.newClient(prefs.dohEnabled, timeoutSeconds = 10L)

        val request = Request.Builder()
            .url(BuildConfig.GITHUB_RELEASES_API)
            .header("Accept", "application/vnd.github+json")
            .header("User-Agent", "AkMovieVerse-Android/${BuildConfig.VERSION_NAME}")
            .build()

        return try {
            client.newCall(request).execute().use { response ->
                if (!response.isSuccessful) return Result.success()
                val body = response.body?.string() ?: return Result.success()
                val json = JSONObject(body)
                if (json.optBoolean("draft", false) || json.optBoolean("prerelease", false)) {
                    return Result.success()
                }
                val remoteVersion = json.optString("tag_name").removePrefix("v").trim()
                if (remoteVersion.isEmpty()) return Result.success()

                if (AppUpdater.isNewerVersion(remoteVersion, BuildConfig.VERSION_NAME) &&
                    prefs.lastNotifiedVersion != remoteVersion
                ) {
                    prefs.lastNotifiedVersion = remoteVersion
                    postUpdateNotification(remoteVersion)
                }
            }
            Result.success()
        } catch (_: Exception) {
            Result.retry()
        }
    }

    private fun postUpdateNotification(version: String) {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
            val granted = ContextCompat.checkSelfPermission(
                applicationContext,
                Manifest.permission.POST_NOTIFICATIONS
            ) == PackageManager.PERMISSION_GRANTED
            if (!granted) return
        }

        ensureChannel()
        val intent = Intent(applicationContext, MainActivity::class.java).apply {
            flags = Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_CLEAR_TOP
            putExtra(EXTRA_TRIGGER_UPDATE, true)
        }
        val pendingIntent = PendingIntent.getActivity(
            applicationContext,
            1001,
            intent,
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
        )

        val notification = NotificationCompat.Builder(applicationContext, CHANNEL_ID)
            .setSmallIcon(R.drawable.ic_splash_logo)
            .setContentTitle(applicationContext.getString(R.string.notif_update_title, "v$version"))
            .setContentText(applicationContext.getString(R.string.notif_update_body))
            .setPriority(NotificationCompat.PRIORITY_DEFAULT)
            .setContentIntent(pendingIntent)
            .setAutoCancel(true)
            .build()

        NotificationManagerCompat.from(applicationContext).notify(NOTIF_ID, notification)
    }

    private fun ensureChannel() {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
            val manager = applicationContext.getSystemService(Context.NOTIFICATION_SERVICE) as NotificationManager
            if (manager.getNotificationChannel(CHANNEL_ID) == null) {
                val channel = NotificationChannel(
                    CHANNEL_ID,
                    "App Updates",
                    NotificationManager.IMPORTANCE_DEFAULT
                ).apply {
                    description = "Notifications when a new AkMovieVerse APK version is released"
                }
                manager.createNotificationChannel(channel)
            }
        }
    }

    companion object {
        private const val WORK_NAME = "akmovieverse_update_check"
        private const val CHANNEL_ID = "akmovieverse_updates"
        private const val NOTIF_ID = 7001
        const val EXTRA_TRIGGER_UPDATE = "trigger_update_check"

        fun schedule(context: Context) {
            val constraints = Constraints.Builder()
                .setRequiredNetworkType(NetworkType.CONNECTED)
                .build()

            val request = PeriodicWorkRequestBuilder<UpdateCheckWorker>(12, TimeUnit.HOURS)
                .setConstraints(constraints)
                .build()

            WorkManager.getInstance(context.applicationContext).enqueueUniquePeriodicWork(
                WORK_NAME,
                ExistingPeriodicWorkPolicy.KEEP,
                request
            )
        }
    }
}
