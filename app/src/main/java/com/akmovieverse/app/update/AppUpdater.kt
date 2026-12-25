package com.akmovieverse.app.update

import android.app.Activity
import android.content.Intent
import android.net.Uri
import android.os.Build
import android.provider.Settings
import android.widget.ProgressBar
import android.widget.TextView
import android.widget.Toast
import androidx.core.content.FileProvider
import com.akmovieverse.app.BuildConfig
import com.akmovieverse.app.R
import com.akmovieverse.app.network.DohClient
import com.akmovieverse.app.prefs.AppPreferences
import com.google.android.material.dialog.MaterialAlertDialogBuilder
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import okhttp3.OkHttpClient
import okhttp3.Request
import org.json.JSONObject
import java.io.File
import java.io.FileOutputStream
import java.util.concurrent.TimeUnit

data class ReleaseInfo(
    val versionName: String,
    val releaseNotes: String,
    val apkDownloadUrl: String
)

/**
 * Checks GitHub Releases API for newer APK builds and handles in-app download + install
 * via [FileProvider] and `REQUEST_INSTALL_PACKAGES`.
 */
class AppUpdater(
    private val activity: Activity,
    private val scope: CoroutineScope,
    private val prefs: AppPreferences
) {
    private fun client() = DohClient.newClient(prefs.dohEnabled, timeoutSeconds = 20L)

    private var pendingInstallApk: File? = null

    fun checkForUpdates(manualCheck: Boolean = false) {
        scope.launch {
            val release = fetchLatestRelease()
            if (release != null && isNewerVersion(release.versionName, BuildConfig.VERSION_NAME)) {
                showUpdateDialog(release)
            } else if (manualCheck) {
                Toast.makeText(activity, R.string.up_to_date, Toast.LENGTH_SHORT).show()
            }
        }
    }

    fun onResumeCheckPendingInstall() {
        val apkFile = pendingInstallApk ?: return
        if (apkFile.exists() && canInstallPackages()) {
            pendingInstallApk = null
            launchApkInstaller(apkFile)
        }
    }

    private suspend fun fetchLatestRelease(): ReleaseInfo? = withContext(Dispatchers.IO) {
        try {
            val request = Request.Builder()
                .url(BuildConfig.GITHUB_RELEASES_API)
                .header("Accept", "application/vnd.github+json")
                .header("User-Agent", "AkMovieVerse-Android/${BuildConfig.VERSION_NAME}")
                .build()

            client().newCall(request).execute().use { response ->
                if (!response.isSuccessful) return@withContext null
                val body = response.body?.string() ?: return@withContext null
                val json = JSONObject(body)
                if (json.optBoolean("draft", false) || json.optBoolean("prerelease", false)) {
                    return@withContext null
                }

                val tagName = json.optString("tag_name").removePrefix("v").trim()
                if (tagName.isEmpty()) return@withContext null

                val assets = json.optJSONArray("assets") ?: return@withContext null
                var apkUrl: String? = null
                for (i in 0 until assets.length()) {
                    val asset = assets.optJSONObject(i) ?: continue
                    val name = asset.optString("name")
                    if (name.endsWith(".apk", ignoreCase = true)) {
                        apkUrl = asset.optString("browser_download_url")
                        break
                    }
                }
                if (apkUrl.isNullOrBlank()) return@withContext null

                ReleaseInfo(
                    versionName = tagName,
                    releaseNotes = json.optString("body").ifBlank { "Bug fixes and performance improvements." },
                    apkDownloadUrl = apkUrl
                )
            }
        } catch (_: Exception) {
            null
        }
    }

    private fun showUpdateDialog(release: ReleaseInfo) {
        if (activity.isFinishing || activity.isDestroyed) return

        MaterialAlertDialogBuilder(activity)
            .setTitle(activity.getString(R.string.update_available_title, "v${release.versionName}"))
            .setMessage(release.releaseNotes.take(600))
            .setPositiveButton(R.string.update_now) { _, _ ->
                downloadAndInstall(release)
            }
            .setNegativeButton(R.string.update_later, null)
            .show()
    }

    private fun downloadAndInstall(release: ReleaseInfo) {
        val progressView = activity.layoutInflater.inflate(R.layout.dialog_download_progress, null)
        val progressBar = progressView.findViewById<ProgressBar>(R.id.downloadProgressBar)
        val progressText = progressView.findViewById<TextView>(R.id.downloadProgressText)

        val progressDialog = MaterialAlertDialogBuilder(activity)
            .setTitle(R.string.downloading_update)
            .setView(progressView)
            .setCancelable(false)
            .create()
        progressDialog.show()

        scope.launch {
            val apkFile = downloadApk(release.apkDownloadUrl) { percent ->
                withContext(Dispatchers.Main) {
                    if (percent >= 0) {
                        progressBar.isIndeterminate = false
                        progressBar.progress = percent
                        progressText.text = "$percent%"
                    } else {
                        progressBar.isIndeterminate = true
                        progressText.text = activity.getString(R.string.downloading_update)
                    }
                }
            }

            withContext(Dispatchers.Main) {
                progressDialog.dismiss()
                if (apkFile == null) {
                    Toast.makeText(activity, "Failed to download update.", Toast.LENGTH_SHORT).show()
                    return@withContext
                }
                installOrRequestPermission(apkFile)
            }
        }
    }

    private suspend fun downloadApk(
        url: String,
        onProgress: suspend (Int) -> Unit
    ): File? = withContext(Dispatchers.IO) {
        try {
            val updatesDir = File(activity.cacheDir, "updates").apply { mkdirs() }
            val outFile = File(updatesDir, "akmovieverse-update.apk")

            val request = Request.Builder().url(url).build()
            client().newCall(request).execute().use { response ->
                if (!response.isSuccessful) return@withContext null
                val body = response.body ?: return@withContext null
                val totalBytes = body.contentLength()

                body.byteStream().use { input ->
                    FileOutputStream(outFile).use { output ->
                        val buffer = ByteArray(8192)
                        var bytesRead: Int
                        var downloaded = 0L
                        var lastReported = -1

                        while (input.read(buffer).also { bytesRead = it } != -1) {
                            output.write(buffer, 0, bytesRead)
                            downloaded += bytesRead
                            if (totalBytes > 0) {
                                val pct = ((downloaded * 100) / totalBytes).toInt()
                                if (pct != lastReported) {
                                    lastReported = pct
                                    onProgress(pct)
                                }
                            } else if (lastReported == -1) {
                                lastReported = 0
                                onProgress(-1)
                            }
                        }
                    }
                }
                outFile
            }
        } catch (_: Exception) {
            null
        }
    }

    private fun installOrRequestPermission(apkFile: File) {
        if (!canInstallPackages()) {
            pendingInstallApk = apkFile
            Toast.makeText(activity, R.string.install_permission_needed, Toast.LENGTH_LONG).show()
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
                val intent = Intent(
                    Settings.ACTION_MANAGE_UNKNOWN_APP_SOURCES,
                    Uri.parse("package:${activity.packageName}")
                )
                activity.startActivity(intent)
            }
            return
        }
        launchApkInstaller(apkFile)
    }

    private fun canInstallPackages(): Boolean {
        return if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
            activity.packageManager.canRequestPackageInstalls()
        } else {
            true
        }
    }

    private fun launchApkInstaller(apkFile: File) {
        val uri = FileProvider.getUriForFile(
            activity,
            "${activity.packageName}.fileprovider",
            apkFile
        )
        val intent = Intent(Intent.ACTION_VIEW).apply {
            setDataAndType(uri, "application/vnd.android.package-archive")
            addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
            addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
        }
        activity.startActivity(intent)
    }

    companion object {
        fun isNewerVersion(remote: String, current: String): Boolean {
            val remoteParts = remote.split(".").mapNotNull { it.filter(Char::isDigit).toIntOrNull() }
            val currentParts = current.split(".").mapNotNull { it.filter(Char::isDigit).toIntOrNull() }
            val maxLen = maxOf(remoteParts.size, currentParts.size)
            for (i in 0 until maxLen) {
                val r = remoteParts.getOrElse(i) { 0 }
                val c = currentParts.getOrElse(i) { 0 }
                if (r > c) return true
                if (r < c) return false
            }
            return false
        }
    }
}
