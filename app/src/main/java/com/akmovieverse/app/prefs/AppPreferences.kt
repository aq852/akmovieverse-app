package com.akmovieverse.app.prefs

import android.content.Context

/**
 * Persists user toggles for PiP, Ad-Shield, Cloudflare DoH, mirror selection, and update notifications.
 */
class AppPreferences(context: Context) {

    private val prefs = context.applicationContext.getSharedPreferences("akmovieverse_prefs", Context.MODE_PRIVATE)

    var pipEnabled: Boolean
        get() = prefs.getBoolean(KEY_PIP_ENABLED, true)
        set(value) = prefs.edit().putBoolean(KEY_PIP_ENABLED, value).apply()

    var adShieldEnabled: Boolean
        get() = prefs.getBoolean(KEY_AD_SHIELD, true)
        set(value) = prefs.edit().putBoolean(KEY_AD_SHIELD, value).apply()

    var dohEnabled: Boolean
        get() = prefs.getBoolean(KEY_DOH_ENABLED, false)
        set(value) = prefs.edit().putBoolean(KEY_DOH_ENABLED, value).apply()

    var appLockEnabled: Boolean
        get() = prefs.getBoolean(KEY_APP_LOCK, false)
        set(value) = prefs.edit().putBoolean(KEY_APP_LOCK, value).apply()

    var desktopModeEnabled: Boolean
        get() = prefs.getBoolean(KEY_DESKTOP_MODE, false)
        set(value) = prefs.edit().putBoolean(KEY_DESKTOP_MODE, value).apply()

    var dismissedAnnouncementId: String
        get() = prefs.getString(KEY_DISMISSED_ANNOUNCEMENT, "").orEmpty()
        set(value) = prefs.edit().putString(KEY_DISMISSED_ANNOUNCEMENT, value).apply()

    var lastHealthyMirror: String
        get() = prefs.getString(KEY_LAST_MIRROR, "").orEmpty()
        set(value) = prefs.edit().putString(KEY_LAST_MIRROR, value).apply()

    var lastNotifiedVersion: String
        get() = prefs.getString(KEY_LAST_NOTIFIED_VERSION, "").orEmpty()
        set(value) = prefs.edit().putString(KEY_LAST_NOTIFIED_VERSION, value).apply()

    fun addDownloadId(id: Long) {
        val current = getDownloadIds().toMutableSet()
        current.add(id.toString())
        prefs.edit().putStringSet(KEY_DOWNLOAD_IDS, current).apply()
    }

    fun getDownloadIds(): Set<String> =
        prefs.getStringSet(KEY_DOWNLOAD_IDS, emptySet())?.toSet() ?: emptySet()

    fun setDownloadIds(ids: Set<String>) {
        prefs.edit().putStringSet(KEY_DOWNLOAD_IDS, ids).apply()
    }

    companion object {
        private const val KEY_PIP_ENABLED = "pip_enabled"
        private const val KEY_AD_SHIELD = "ad_shield_enabled"
        private const val KEY_DOH_ENABLED = "doh_enabled"
        private const val KEY_APP_LOCK = "app_lock_enabled"
        private const val KEY_DESKTOP_MODE = "desktop_mode_enabled"
        private const val KEY_DISMISSED_ANNOUNCEMENT = "dismissed_announcement_id"
        private const val KEY_LAST_MIRROR = "last_healthy_mirror"
        private const val KEY_LAST_NOTIFIED_VERSION = "last_notified_version"
        private const val KEY_DOWNLOAD_IDS = "tracked_download_ids"
    }
}
