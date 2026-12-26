package com.akmovieverse.app.webview

import android.app.Activity
import android.content.Intent
import android.content.pm.ActivityInfo
import android.net.Uri
import android.os.Message
import android.view.View
import android.view.ViewGroup
import android.webkit.WebChromeClient
import android.webkit.WebResourceRequest
import android.webkit.WebView
import android.webkit.WebViewClient
import android.widget.FrameLayout
import androidx.core.view.WindowCompat
import androidx.core.view.WindowInsetsCompat
import androidx.core.view.WindowInsetsControllerCompat

/**
 * Custom [WebChromeClient] supporting fullscreen HTML5 video playback with automatic
 * landscape orientation lock, immersive system bars, and smart popup/target="_blank" handling.
 */
class StreamWebChromeClient(
    private val activity: Activity,
    private val fullscreenWrapper: View,
    private val fullscreenContainer: FrameLayout,
    private val contentContainer: View,
    private val appHostsProvider: () -> Set<String>,
    private val onProgressChangedCallback: (Int) -> Unit,
    private val onFullscreenChangedCallback: (Boolean) -> Unit = {}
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
        fullscreenWrapper.visibility = View.VISIBLE
        fullscreenContainer.addView(
            view,
            FrameLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT,
                ViewGroup.LayoutParams.MATCH_PARENT
            )
        )

        activity.requestedOrientation = ActivityInfo.SCREEN_ORIENTATION_SENSOR_LANDSCAPE
        setImmersiveMode(enabled = true)
        onFullscreenChangedCallback(true)
    }

    override fun onHideCustomView() {
        val currentView = customView ?: return
        fullscreenContainer.removeView(currentView)
        fullscreenWrapper.visibility = View.GONE
        contentContainer.visibility = View.VISIBLE

        customViewCallback?.onCustomViewHidden()
        customView = null
        customViewCallback = null

        activity.requestedOrientation = ActivityInfo.SCREEN_ORIENTATION_UNSPECIFIED
        setImmersiveMode(enabled = false)
        onFullscreenChangedCallback(false)
    }

    /**
     * Intercepts `window.open()` / `target="_blank"` requests.
     * - Drops ad popunders silently.
     * - Routes magnet/Telegram/direct downloads natively.
     * - Loads allowed links (including HubCloud/GDFlix buttons) in the main WebView,
     *   using a temporary WebViewTransport when hitTestResult.extra is null (e.g., tapping
     *   an icon/span inside an `<a target="_blank">` button).
     */
    override fun onCreateWindow(
        view: WebView?,
        isDialog: Boolean,
        isUserGesture: Boolean,
        resultMsg: Message?
    ): Boolean {
        val parentWebView = view ?: return false
        val targetUrl = parentWebView.hitTestResult?.extra

        if (!targetUrl.isNullOrBlank()) {
            routeNewWindowUrl(parentWebView, targetUrl, isUserGesture)
            return false
        }

        if (!isUserGesture || resultMsg == null) {
            return false
        }

        // hitTestResult.extra can be null when tapping child elements inside <a target="_blank">.
        // Use a temporary WebView via WebViewTransport to resolve the actual destination URL.
        val transport = resultMsg.obj as? WebView.WebViewTransport ?: return false
        val tempWebView = WebView(activity)
        tempWebView.webViewClient = object : WebViewClient() {
            override fun shouldOverrideUrlLoading(
                wv: WebView?,
                request: WebResourceRequest?
            ): Boolean {
                val url = request?.url?.toString()
                if (!url.isNullOrBlank()) {
                    routeNewWindowUrl(parentWebView, url, isUserGesture = true)
                }
                tempWebView.destroy()
                return true
            }
        }
        transport.webView = tempWebView
        resultMsg.sendToTarget()
        return true
    }

    private fun routeNewWindowUrl(
        parentWebView: WebView,
        url: String,
        isUserGesture: Boolean
    ) {
        if (AdBlocker.isAdRequest(url)) return
        if (ExternalLinkHandler.handleSpecialUrl(activity, url)) return

        if (AdBlocker.shouldAllowTopLevelNavigation(url, appHostsProvider())) {
            parentWebView.loadUrl(url)
            return
        }

        // For user-tapped external links (e.g. unknown cloud hosters), open in external browser
        if (isUserGesture && (url.startsWith("https://") || url.startsWith("http://"))) {
            runCatching {
                activity.startActivity(
                    Intent(Intent.ACTION_VIEW, Uri.parse(url))
                        .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
                )
            }
        }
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
