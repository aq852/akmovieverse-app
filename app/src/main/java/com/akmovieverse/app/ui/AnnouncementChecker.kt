package com.akmovieverse.app.ui

import android.app.Activity
import com.akmovieverse.app.BuildConfig
import com.akmovieverse.app.network.DohClient
import com.akmovieverse.app.prefs.AppPreferences
import com.google.android.material.dialog.MaterialAlertDialogBuilder
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import okhttp3.Request
import org.json.JSONObject

/**
 * Fetches `announcements.json` from GitHub on launch and displays an in-app
 * broadcast dialog when `active` is true and the announcement ID hasn't been dismissed.
 */
object AnnouncementChecker {

    fun check(
        activity: Activity,
        scope: CoroutineScope,
        prefs: AppPreferences,
        onOpenUrl: (String) -> Unit
    ) {
        scope.launch {
            val data = fetchAnnouncement(prefs.dohEnabled) ?: return@launch
            val id = data.optString("id").trim()
            val active = data.optBoolean("active", false)
            if (!active || id.isEmpty() || id == prefs.dismissedAnnouncementId) {
                return@launch
            }
            val title = data.optString("title").ifBlank { "AkMovieVerse Notice" }
            val message = data.optString("message").trim()
            if (message.isEmpty()) return@launch
            val actionText = data.optString("actionText").trim()
            val actionUrl = data.optString("actionUrl").trim()

            if (activity.isFinishing || activity.isDestroyed) return@launch

            val builder = MaterialAlertDialogBuilder(activity)
                .setTitle(title)
                .setMessage(message)
                .setNegativeButton("Dismiss") { _, _ ->
                    prefs.dismissedAnnouncementId = id
                }

            if (actionText.isNotEmpty() && actionUrl.isNotEmpty()) {
                builder.setPositiveButton(actionText) { _, _ ->
                    prefs.dismissedAnnouncementId = id
                    onOpenUrl(actionUrl)
                }
            }
            builder.show()
        }
    }

    private suspend fun fetchAnnouncement(useDoh: Boolean): JSONObject? =
        withContext(Dispatchers.IO) {
            try {
                val client = DohClient.newClient(useDoh, timeoutSeconds = 4L)
                val req = Request.Builder()
                    .url(BuildConfig.ANNOUNCEMENTS_URL)
                    .header("Accept", "application/json")
                    .build()
                client.newCall(req).execute().use { resp ->
                    if (!resp.isSuccessful) return@withContext null
                    val body = resp.body?.string() ?: return@withContext null
                    JSONObject(body)
                }
            } catch (_: Exception) {
                null
            }
        }
}
