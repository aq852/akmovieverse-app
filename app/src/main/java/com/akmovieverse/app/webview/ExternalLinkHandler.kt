package com.akmovieverse.app.webview

import android.app.DownloadManager
import android.content.ActivityNotFoundException
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.net.Uri
import android.os.Environment
import android.provider.Settings
import android.webkit.URLUtil
import android.widget.Toast
import com.akmovieverse.app.R
import com.akmovieverse.app.prefs.AppPreferences

/**
 * Routes magnet links, Telegram links, and direct media/download URLs
 * to 1DM / 1DM+ / 1DM Lite, torrent apps, Telegram, or Android DownloadManager.
 */
object ExternalLinkHandler {

    private val idmPackages = listOf(
        "idm.internet.download.manager.plus",
        "idm.internet.download.manager",
        "idm.internet.download.manager.lite"
    )

    private val telegramPackages = listOf(
        "org.telegram.messenger",
        "org.telegram.messenger.web",
        "org.thunderdog.challegram"
    )

    private val castPackages = listOf(
        "com.instantbits.cast.webvideo",
        "com.bubblesoft.android.bubbleupnp",
        "de.twoapps.cast"
    )

    private val downloadableExtensions = listOf(
        ".mp4", ".mkv", ".avi", ".mov", ".webm", ".flv", ".ts",
        ".zip", ".rar", ".7z", ".apk", ".srt", ".ass", ".pdf"
    )

    fun isDirectDownloadUrl(url: String): Boolean {
        val lower = url.lowercase()
        val path = runCatching { Uri.parse(lower).path.orEmpty() }.getOrDefault(lower)
        if (downloadableExtensions.any { path.endsWith(it) }) return true
        return lower.contains("download=1") || lower.contains("dl=1")
    }

    fun isTelegramUrl(url: String): Boolean {
        val lower = url.lowercase()
        return lower.startsWith("tg:") ||
            lower.contains("://t.me/") ||
            lower.contains("://telegram.me/")
    }

    fun isMagnetUrl(url: String): Boolean = url.startsWith("magnet:", ignoreCase = true)

    fun handleSpecialUrl(context: Context, url: String): Boolean {
        return when {
            isMagnetUrl(url) -> {
                openMagnetLink(context, url)
                true
            }
            isTelegramUrl(url) -> {
                openTelegramLink(context, url)
                true
            }
            isDirectDownloadUrl(url) -> {
                downloadWith1dmOrFallback(context, url, null, null)
                true
            }
            else -> false
        }
    }

    fun openMagnetLink(context: Context, magnetUrl: String) {
        val intent = Intent(Intent.ACTION_VIEW, Uri.parse(magnetUrl)).apply {
            addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
        }
        try {
            context.startActivity(intent)
        } catch (_: ActivityNotFoundException) {
            Toast.makeText(context, R.string.no_torrent_app, Toast.LENGTH_LONG).show()
        }
    }

    fun openTelegramLink(context: Context, url: String) {
        val uri = Uri.parse(url)
        for (pkg in telegramPackages) {
            if (isPackageInstalled(context, pkg)) {
                val intent = Intent(Intent.ACTION_VIEW, uri).apply {
                    setPackage(pkg)
                    addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
                }
                if (runCatching { context.startActivity(intent) }.isSuccess) return
            }
        }
        // Fallback to default browser / chooser
        runCatching {
            context.startActivity(
                Intent(Intent.ACTION_VIEW, uri).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
            )
        }
    }

    fun downloadWith1dmOrFallback(
        context: Context,
        url: String,
        contentDisposition: String?,
        mimeType: String?
    ) {
        val uri = Uri.parse(url)
        for (pkg in idmPackages) {
            if (isPackageInstalled(context, pkg)) {
                val idmIntent = Intent(Intent.ACTION_VIEW, uri).apply {
                    setPackage(pkg)
                    addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
                }
                if (runCatching { context.startActivity(idmIntent) }.isSuccess) return
            }
        }

        // Fallback to system DownloadManager
        runCatching {
            val fileName = URLUtil.guessFileName(url, contentDisposition, mimeType)
            val request = DownloadManager.Request(uri).apply {
                setTitle(fileName)
                setDescription(context.getString(R.string.app_name))
                setNotificationVisibility(DownloadManager.Request.VISIBILITY_VISIBLE_NOTIFY_COMPLETED)
                setDestinationInExternalPublicDir(Environment.DIRECTORY_DOWNLOADS, fileName)
                if (!mimeType.isNullOrBlank()) {
                    setMimeType(mimeType)
                }
            }
            val dm = context.getSystemService(Context.DOWNLOAD_SERVICE) as DownloadManager
            val downloadId = dm.enqueue(request)
            AppPreferences(context).addDownloadId(downloadId)
            Toast.makeText(context, R.string.download_started, Toast.LENGTH_SHORT).show()
        }.onFailure {
            // Final fallback: open in external browser
            runCatching {
                context.startActivity(
                    Intent(Intent.ACTION_VIEW, uri).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
                )
            }
        }
    }

    fun openInExternalPlayer(context: Context, streamUrl: String, referer: String? = null) {
        val intent = Intent(Intent.ACTION_VIEW).apply {
            setDataAndType(Uri.parse(streamUrl), "video/*")
            addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
            val headerList = mutableListOf<String>()
            if (!referer.isNullOrBlank()) {
                headerList.add("Referer")
                headerList.add(referer)
                runCatching {
                    val refUri = Uri.parse(referer)
                    if (!refUri.scheme.isNullOrBlank() && !refUri.host.isNullOrBlank()) {
                        headerList.add("Origin")
                        headerList.add("${refUri.scheme}://${refUri.host}")
                    }
                }
            }
            if (headerList.isNotEmpty()) {
                putExtra("headers", headerList.toTypedArray())
            }
        }
        try {
            context.startActivity(Intent.createChooser(intent, "Open with Video Player"))
        } catch (_: ActivityNotFoundException) {
            Toast.makeText(context, R.string.no_video_player, Toast.LENGTH_SHORT).show()
        }
    }

    fun castToTv(context: Context, streamUrl: String?, referer: String? = null) {
        if (!streamUrl.isNullOrBlank()) {
            val uri = Uri.parse(streamUrl)
            for (pkg in castPackages) {
                if (isPackageInstalled(context, pkg)) {
                    val castIntent = Intent(Intent.ACTION_VIEW).apply {
                        setDataAndType(uri, "video/*")
                        setPackage(pkg)
                        addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
                        if (!referer.isNullOrBlank()) {
                            putExtra("headers", arrayOf("Referer", referer))
                        }
                    }
                    if (runCatching { context.startActivity(castIntent) }.isSuccess) return
                }
            }
        }

        // Fallback: open Android system Cast / Wireless Display settings
        Toast.makeText(context, R.string.opening_cast_settings, Toast.LENGTH_SHORT).show()
        val castSettings = Intent(Settings.ACTION_CAST_SETTINGS).apply {
            addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
        }
        runCatching { context.startActivity(castSettings) }.onFailure {
            runCatching {
                context.startActivity(
                    Intent(Settings.ACTION_SETTINGS).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
                )
            }
        }
    }

    private fun isPackageInstalled(context: Context, packageName: String): Boolean {
        return try {
            context.packageManager.getPackageInfo(packageName, 0)
            true
        } catch (_: PackageManager.NameNotFoundException) {
            false
        }
    }
}
