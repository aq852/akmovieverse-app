package com.akmovieverse.app.webview

import android.content.Context
import android.graphics.Bitmap
import android.webkit.WebResourceError
import android.webkit.WebResourceRequest
import android.webkit.WebResourceResponse
import android.webkit.WebView
import android.webkit.WebViewClient

/**
 * Custom [WebViewClient] that blocks ad/popunder requests, routes magnet/Telegram/1DM
 * links natively, and reports page lifecycle events to the host Activity.
 */
class StreamWebViewClient(
    private val context: Context,
    private val appHostsProvider: () -> Set<String>,
    private val onPageStartedCallback: () -> Unit,
    private val onPageFinishedCallback: () -> Unit,
    private val onMainFrameErrorCallback: () -> Unit
) : WebViewClient() {

    override fun shouldInterceptRequest(
        view: WebView?,
        request: WebResourceRequest?
    ): WebResourceResponse? {
        val url = request?.url?.toString() ?: return super.shouldInterceptRequest(view, request)
        if (AdBlocker.isAdRequest(url)) {
            return AdBlocker.emptyResponse()
        }
        return super.shouldInterceptRequest(view, request)
    }

    override fun shouldOverrideUrlLoading(view: WebView?, request: WebResourceRequest?): Boolean {
        val url = request?.url?.toString() ?: return false

        // 1. Handle magnet, Telegram, and direct downloads natively
        if (ExternalLinkHandler.handleSpecialUrl(context, url)) {
            return true
        }

        // 2. Block intent:// and other non-http(s) ad schemes
        val scheme = request.url?.scheme?.lowercase()
        if (scheme != "http" && scheme != "https") {
            return true
        }

        // 3. Only allow top-level navigation to AkMovieVerse or known video embeds
        if (!AdBlocker.shouldAllowTopLevelNavigation(url, appHostsProvider())) {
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
}
