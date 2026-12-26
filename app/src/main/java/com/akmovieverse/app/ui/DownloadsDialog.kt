package com.akmovieverse.app.ui

import android.app.DownloadManager
import android.content.Context
import android.content.Intent
import android.database.Cursor
import android.widget.Toast
import com.akmovieverse.app.R
import com.akmovieverse.app.prefs.AppPreferences
import com.google.android.material.dialog.MaterialAlertDialogBuilder

/**
 * Displays downloads started via Android's built-in [DownloadManager] (for users without 1DM),
 * showing progress/status and allowing tap-to-open or clearing completed entries.
 */
object DownloadsDialog {

    private data class DownloadEntry(
        val id: Long,
        val title: String,
        val status: Int,
        val statusLabel: String,
        val mimeType: String?
    )

    fun show(context: Context, prefs: AppPreferences) {
        val dm = context.getSystemService(Context.DOWNLOAD_SERVICE) as DownloadManager
        val ids = prefs.getDownloadIds().mapNotNull { it.toLongOrNull() }.toLongArray()

        if (ids.isEmpty()) {
            MaterialAlertDialogBuilder(context)
                .setTitle(R.string.menu_downloads)
                .setMessage(R.string.downloads_empty)
                .setPositiveButton("OK", null)
                .show()
            return
        }

        val entries = mutableListOf<DownloadEntry>()
        val query = DownloadManager.Query().setFilterById(*ids)
        dm.query(query)?.use { cursor ->
            val idxId = cursor.getColumnIndex(DownloadManager.COLUMN_ID)
            val idxTitle = cursor.getColumnIndex(DownloadManager.COLUMN_TITLE)
            val idxStatus = cursor.getColumnIndex(DownloadManager.COLUMN_STATUS)
            val idxBytes = cursor.getColumnIndex(DownloadManager.COLUMN_BYTES_DOWNLOADED_SO_FAR)
            val idxTotal = cursor.getColumnIndex(DownloadManager.COLUMN_TOTAL_SIZE_BYTES)
            val idxMime = cursor.getColumnIndex(DownloadManager.COLUMN_MEDIA_TYPE)

            while (cursor.moveToNext()) {
                val id = cursor.getLong(idxId)
                val title = cursor.getString(idxTitle)?.ifBlank { "Download #$id" } ?: "Download #$id"
                val status = cursor.getInt(idxStatus)
                val downloaded = cursor.getLong(idxBytes)
                val total = cursor.getLong(idxTotal)
                val mime = cursor.getString(idxMime)
                val label = formatStatus(status, downloaded, total)
                entries.add(DownloadEntry(id, title, status, label, mime))
            }
        }

        if (entries.isEmpty()) {
            prefs.setDownloadIds(emptySet())
            MaterialAlertDialogBuilder(context)
                .setTitle(R.string.menu_downloads)
                .setMessage(R.string.downloads_empty)
                .setPositiveButton("OK", null)
                .show()
            return
        }

        val displayItems = entries.map { "${it.title}\n${it.statusLabel}" }.toTypedArray()

        MaterialAlertDialogBuilder(context)
            .setTitle(R.string.menu_downloads)
            .setItems(displayItems) { _, which ->
                val item = entries[which]
                if (item.status == DownloadManager.STATUS_SUCCESSFUL) {
                    val uri = dm.getUriForDownloadedFile(item.id)
                    if (uri != null) {
                        val openIntent = Intent(Intent.ACTION_VIEW).apply {
                            setDataAndType(uri, item.mimeType ?: "*/*")
                            addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION or Intent.FLAG_ACTIVITY_NEW_TASK)
                        }
                        runCatching { context.startActivity(openIntent) }.onFailure {
                            Toast.makeText(context, "No app found to open this file.", Toast.LENGTH_SHORT).show()
                        }
                    }
                } else {
                    Toast.makeText(context, item.statusLabel, Toast.LENGTH_SHORT).show()
                }
            }
            .setNeutralButton(R.string.downloads_clear) { _, _ ->
                val remaining = entries
                    .filter { it.status == DownloadManager.STATUS_RUNNING || it.status == DownloadManager.STATUS_PENDING }
                    .map { it.id.toString() }
                    .toSet()
                prefs.setDownloadIds(remaining)
            }
            .setPositiveButton("Close", null)
            .show()
    }

    private fun formatStatus(status: Int, downloaded: Long, total: Long): String {
        return when (status) {
            DownloadManager.STATUS_SUCCESSFUL -> "Completed (${formatMb(total)}) · Tap to open"
            DownloadManager.STATUS_RUNNING -> {
                if (total > 0) {
                    val pct = ((downloaded * 100) / total).toInt()
                    "Downloading $pct% (${formatMb(downloaded)} / ${formatMb(total)})"
                } else {
                    "Downloading (${formatMb(downloaded)})"
                }
            }
            DownloadManager.STATUS_PENDING -> "Pending…"
            DownloadManager.STATUS_PAUSED -> "Paused"
            DownloadManager.STATUS_FAILED -> "Failed"
            else -> "Unknown"
        }
    }

    private fun formatMb(bytes: Long): String {
        if (bytes <= 0) return "0 MB"
        val mb = bytes / (1024.0 * 1024.0)
        return String.format("%.1f MB", mb)
    }
}
