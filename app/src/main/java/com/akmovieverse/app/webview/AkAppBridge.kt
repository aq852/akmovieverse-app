package com.akmovieverse.app.webview

import android.webkit.JavascriptInterface

/**
 * Exposed to the web app as `window.AkApp` so the web header can swap its
 * redundant My List icon for a native Menu button when running inside the Android app.
 */
class AkAppBridge(
    private val onOpenMenu: () -> Unit,
    private val onNavigating: () -> Unit = {}
) {
    @JavascriptInterface
    fun isNativeApp(): Boolean = true

    @JavascriptInterface
    fun openMenu() {
        onOpenMenu()
    }

    @JavascriptInterface
    fun notifyNavigating() {
        onNavigating()
    }
}
