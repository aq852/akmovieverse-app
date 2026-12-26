package com.akmovieverse.app.webview

import android.content.Context
import android.graphics.Bitmap
import android.net.Uri
import android.webkit.WebResourceError
import android.webkit.WebResourceRequest
import android.webkit.WebResourceResponse
import android.webkit.WebView
import android.webkit.WebViewClient

/**
 * Custom [WebViewClient] that blocks ad/popunder requests (when Ad-Shield is enabled),
 * detects playable stream URLs (.m3u8/.mpd/.mp4/.mkv) for external player handoff,
 * and routes magnet/Telegram/1DM links natively.
 */
class StreamWebViewClient(
    private val context: Context,
    private val appHostsProvider: () -> Set<String>,
    private val adShieldEnabledProvider: () -> Boolean,
    private val onStreamDetectedCallback: (url: String, referer: String?) -> Unit,
    private val onPageStartedCallback: () -> Unit,
    private val onPageFinishedCallback: () -> Unit,
    private val onMainFrameErrorCallback: () -> Unit
) : WebViewClient() {

    private val streamExtensions = listOf(".m3u8", ".mpd", ".mp4", ".mkv", ".webm")

    override fun shouldInterceptRequest(
        view: WebView?,
        request: WebResourceRequest?
    ): WebResourceResponse? {
        val url = request?.url?.toString() ?: return super.shouldInterceptRequest(view, request)
        if (adShieldEnabledProvider() && AdBlocker.isAdRequest(url)) {
            return AdBlocker.emptyResponse()
        }

        if (isStreamUrl(url)) {
            val referer = request.requestHeaders?.get("Referer")
                ?: request.requestHeaders?.get("referer")
            onStreamDetectedCallback(url, referer)
        }
        return super.shouldInterceptRequest(view, request)
    }

    override fun shouldOverrideUrlLoading(view: WebView?, request: WebResourceRequest?): Boolean {
        val url = request?.url?.toString() ?: return false

        if (ExternalLinkHandler.handleSpecialUrl(context, url)) {
            return true
        }

        val scheme = request.url?.scheme?.lowercase()
        if (scheme != "http" && scheme != "https") {
            return true
        }

        if (adShieldEnabledProvider() && !AdBlocker.shouldAllowTopLevelNavigation(url, appHostsProvider())) {
            return true
        }

        return false
    }

    override fun onPageStarted(view: WebView?, url: String?, favicon: Bitmap?) {
        super.onPageStarted(view, url, favicon)
        onPageStartedCallback()
    }

    override fun onPageFinished(view: WebView?, url: String?) {
        super.onPageFinished(view, url)
        onPageFinishedCallback()
    }

    override fun onReceivedError(
        view: WebView?,
        request: WebResourceRequest?,
        error: WebResourceError?
    ) {
        super.onReceivedError(view, request, error)
        if (request?.isForMainFrame == true) {
            onMainFrameErrorCallback()
        }
    }

    private fun isStreamUrl(url: String): Boolean {
        val lower = url.lowercase()
        // Ignore sub-chunks / segments / subtitle files so we keep the main playlist/video URL
        if (lower.contains(".ts?") || lower.endsWith(".ts") ||
            lower.contains("seg-") || lower.contains("chunk-") ||
            lower.contains(".vtt") || lower.contains(".srt")
        ) {
            return false
        }
        val path = runCatching { Uri.parse(lower).path.orEmpty() }.getOrDefault("")
        return streamExtensions.any { path.endsWith(it) || lower.contains("$it?") }
    }
}
