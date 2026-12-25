package com.akmovieverse.app.webview

import android.net.Uri
import android.webkit.WebResourceResponse
import java.io.ByteArrayInputStream

/**
 * Lightweight native ad, popunder, and malicious redirect blocker for streaming embeds.
 */
object AdBlocker {

    private val adHostKeywords = listOf(
        "doubleclick.net",
        "googlesyndication.com",
        "googleadservices.com",
        "adservice.google.",
        "adsterra",
        "popads",
        "popcash",
        "propellerads",
        "exoclick",
        "hilltopads",
        "onclickalgo",
        "juicyads",
        "trafficjunky",
        "adnxs.com",
        "adsrvr.org",
        "rubiconproject.com",
        "pubmatic.com",
        "openx.net",
        "criteo.com",
        "taboola.com",
        "outbrain.com",
        "mgid.com",
        "revcontent.com",
        "acscdn.com",
        "alwingulla.com",
        "a-ads.com",
        "admaven",
        "betteradsystem",
        "clickadu",
        "monetag",
        "pushame",
        "pushub",
        "richpush",
        "tsyndicate",
        "realsrv",
        "mc.yandex.ru",
        "1xbet",
        "bet365",
        "mostbet",
        "melbet",
        "parimatch"
    )

    private val suspiciousRedirectKeywords = listOf(
        "/popunder",
        "/popup",
        "clickunder",
        "adclick",
        "affiliate_id=",
        "utm_source=pop",
        "redirect.php"
    )

    private val allowedEmbedHostSuffixes = listOf(
        "akmovieverse.vercel.app",
        "aonestream.netlify.app",
        "vercel.app",
        "netlify.app",
        "vidsrc.to",
        "vidsrc.me",
        "vidsrc.xyz",
        "vidsrc.cc",
        "vidsrc.in",
        "vidsrc.pm",
        "vidsrc.net",
        "vidlink.pro",
        "embed.su",
        "2embed.cc",
        "2embed.org",
        "autoembed.cc",
        "multiembed.mov",
        "superembed.stream",
        "smashy.stream",
        "megacloud.tv",
        "rabbitstream.net",
        "dokicloud.one",
        "filemoon.sx",
        "streamtape.com",
        "dood.to",
        "dood.la",
        "dood.ws",
        "mp4upload.com",
        "mixdrop.co",
        "streamwish.to",
        "vidplay.site",
        "hianime.to",
        "gogoanime",
        "youtube.com",
        "youtu.be",
        "vimeo.com",
        "cloudflare.com",
        "jsdelivr.net",
        "googleapis.com",
        "gstatic.com",
        "themoviedb.org",
        "tmdb.org",
        "anilist.co",
        "akmovieverse-teleindex.cloud.mistral.run",
        "hubcloud.",
        "gdflix.",
        "gdtot.",
        "filepress.",
        "hubdrive.",
        "vcloud.",
        "pixeldrain.com",
        "gofile.io",
        "buzzheavier.com",
        "mediafire.com",
        "mega.nz",
        "drive.google.com"
    )

    fun isAdRequest(url: String): Boolean {
        val lower = url.lowercase()
        val host = runCatching { Uri.parse(lower).host }.getOrNull().orEmpty()
        if (host.isEmpty()) return false

        if (adHostKeywords.any { host.contains(it) }) {
            return true
        }
        return suspiciousRedirectKeywords.any { lower.contains(it) }
    }

    /**
     * Returns true if top-level navigation to [url] should be allowed inside the WebView.
     * Blocks unknown third-party ad redirects triggered by embed iframes.
     */
    fun shouldAllowTopLevelNavigation(url: String, appHosts: Set<String>): Boolean {
        val uri = runCatching { Uri.parse(url) }.getOrNull() ?: return false
        val scheme = uri.scheme?.lowercase() ?: return false
        if (scheme != "http" && scheme != "https") return false

        val host = uri.host?.lowercase() ?: return false
        if (isAdRequest(url)) return false

        if (appHosts.any { host == it || host.endsWith(".$it") }) {
            return true
        }

        return allowedEmbedHostSuffixes.any { suffix ->
            if (suffix.endsWith(".")) {
                host.startsWith(suffix) || host.contains(".$suffix")
            } else {
                host == suffix || host.endsWith(".$suffix")
            }
        }
    }

    fun emptyResponse(): WebResourceResponse {
        return WebResourceResponse(
            "text/plain",
            "utf-8",
            ByteArrayInputStream(ByteArray(0))
        )
    }
}
