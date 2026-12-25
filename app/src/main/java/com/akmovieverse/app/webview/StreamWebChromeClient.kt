package com.akmovieverse.app.webview

import android.app.Activity
import android.content.pm.ActivityInfo
import android.os.Message
import android.view.View
import android.view.ViewGroup
import android.webkit.WebChromeClient
import android.webkit.WebView
import android.widget.FrameLayout
import androidx.core.view.WindowCompat
import androidx.core.view.WindowInsetsCompat
import androidx.core.view.WindowInsetsControllerCompat

/**
 * Custom [WebChromeClient] supporting fullscreen HTML5 video playback with automatic
 * landscape orientation lock, immersive system bars, and popup window blocking.
 */
class StreamWebChromeClient(
    private val activity: Activity,
    private val fullscreenContainer: FrameLayout,
    private val contentContainer: View,
    private val appHostsProvider: () -> Set<String>,
    private val onProgressChangedCallback: (Int) -> Unit
) : WebChromeClient() {

    private var customView: View? = null
    private var customViewCallback: CustomViewCallback? = null

    val isInFullscreen: Boolean
        get() = customView != null

    override fun onProgressChanged(view: WebView?, newProgress: Int) {
        super.onProgressChanged(view, newProgress)
        onProgressChangedCallback(newProgress)
    }

    override fun onShowCustomView(view: View?, callback: CustomViewCallback?) {
        if (view == null) return
        if (customView != null) {
            callback?.onCustomViewHidden()
            return
        }

        customView = view
        customViewCallback = callback

        contentContainer.visibility = View.GONE
        fullscreenContainer.visibility = View.VISIBLE
        fullscreenContainer.addView(
            view,
            FrameLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT,
                ViewGroup.LayoutParams.MATCH_PARENT
            )
        )

        activity.requestedOrientation = ActivityInfo.SCREEN_ORIENTATION_SENSOR_LANDSCAPE
        setImmersiveMode(enabled = true)
    }

    override fun onHideCustomView() {
        val currentView = customView ?: return
        fullscreenContainer.removeView(currentView)
        fullscreenContainer.visibility = View.GONE
        contentContainer.visibility = View.VISIBLE

        customViewCallback?.onCustomViewHidden()
        customView = null
        customViewCallback = null

        activity.requestedOrientation = ActivityInfo.SCREEN_ORIENTATION_UNSPECIFIED
        setImmersiveMode(enabled = false)
    }

    /**
     * Intercepts `window.open()` / `target="_blank"` popups from embed iframes.
     * Drops ad popups while routing legitimate external links (`t.me/`, `magnet:`) natively.
     */
    override fun onCreateWindow(
        view: WebView?,
        isDialog: Boolean,
        isUserGesture: Boolean,
        resultMsg: Message?
    ): Boolean {
        val hitTest = view?.hitTestResult
        val targetUrl = hitTest?.extra

        if (!targetUrl.isNullOrBlank()) {
            if (ExternalLinkHandler.handleSpecialUrl(activity, targetUrl)) {
                return false
            }
            if (AdBlocker.shouldAllowTopLevelNavigation(targetUrl, appHostsProvider())) {
                view.loadUrl(targetUrl)
            }
        }
        return false
    }

    private fun setImmersiveMode(enabled: Boolean) {
        val window = activity.window
        val controller = WindowCompat.getInsetsController(window, window.decorView)
        if (enabled) {
            controller.systemBarsBehavior =
                WindowInsetsControllerCompat.BEHAVIOR_SHOW_TRANSIENT_BARS_BY_SWIPE
            controller.hide(WindowInsetsCompat.Type.systemBars())
        } else {
            controller.show(WindowInsetsCompat.Type.systemBars())
        }
    }
}
