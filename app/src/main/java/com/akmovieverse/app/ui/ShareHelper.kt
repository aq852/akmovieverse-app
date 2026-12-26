package com.akmovieverse.app.ui

import android.app.Activity
import android.content.Intent
import android.webkit.WebView
import android.widget.Toast
import androidx.core.content.FileProvider
import com.akmovieverse.app.network.DohClient
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import okhttp3.Request
import org.json.JSONObject
import java.io.File
import java.io.FileOutputStream

/**
 * Extracts movie title + poster (`og:image`) from the active WebView page and shares
 * a rich poster image + caption + link to WhatsApp/Telegram/etc.
 */
object ShareHelper {

    fun shareCurrentPage(
        activity: Activity,
        webView: WebView,
        scope: CoroutineScope,
        useDoh: Boolean
    ) {
        val js = """
            (function() {
              var titleEl = document.querySelector('meta[property="og:title"]') || document.querySelector('meta[name="twitter:title"]');
              var imgEl = document.querySelector('meta[property="og:image"]') || document.querySelector('meta[name="twitter:image"]');
              return JSON.stringify({
                title: (titleEl && titleEl.content) ? titleEl.content : (document.title || 'AkMovieVerse'),
                image: (imgEl && imgEl.content) ? imgEl.content : '',
                url: window.location.href
              });
            })();
        """.trimIndent()

        webView.evaluateJavascript(js) { raw ->
            val parsed = runCatching {
                val unquoted = org.json.JSONTokener(raw).nextValue()?.toString().orEmpty()
                JSONObject(unquoted)
            }.getOrNull()

            val title = parsed?.optString("title")?.ifBlank { "AkMovieVerse" } ?: "AkMovieVerse"
            val imageUrl = parsed?.optString("image").orEmpty()
            val pageUrl = parsed?.optString("url")?.ifBlank { webView.url.orEmpty() } ?: webView.url.orEmpty()
            val caption = "🎬 $title\n\nWatch on AkMovieVerse:\n$pageUrl\n\nJoin @AkMovieVerse"

            if (imageUrl.startsWith("http")) {
                scope.launch {
                    val posterFile = downloadPoster(activity, imageUrl, useDoh)
                    if (posterFile != null && posterFile.exists()) {
                        shareImageAndText(activity, posterFile, caption)
                    } else {
                        shareTextOnly(activity, caption)
                    }
                }
            } else {
                shareTextOnly(activity, caption)
            }
        }
    }

    private suspend fun downloadPoster(
        activity: Activity,
        imageUrl: String,
        useDoh: Boolean
    ): File? = withContext(Dispatchers.IO) {
        try {
            val sharesDir = File(activity.cacheDir, "shares").apply { mkdirs() }
            val outFile = File(sharesDir, "poster.jpg")
            val client = DohClient.newClient(useDoh, timeoutSeconds = 5L)
            val req = Request.Builder().url(imageUrl).build()
            client.newCall(req).execute().use { resp ->
                if (!resp.isSuccessful) return@withContext null
                val body = resp.body ?: return@withContext null
                body.byteStream().use { input ->
                    FileOutputStream(outFile).use { output ->
                        input.copyTo(output)
                    }
                }
            }
            outFile
        } catch (_: Exception) {
            null
        }
    }

    private fun shareImageAndText(activity: Activity, posterFile: File, caption: String) {
        runCatching {
            val uri = FileProvider.getUriForFile(
                activity,
                "${activity.packageName}.fileprovider",
                posterFile
            )
            val intent = Intent(Intent.ACTION_SEND).apply {
                type = "image/*"
                putExtra(Intent.EXTRA_STREAM, uri)
                putExtra(Intent.EXTRA_TEXT, caption)
                addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
            }
            activity.startActivity(Intent.createChooser(intent, "Share Movie"))
        }.onFailure {
            shareTextOnly(activity, caption)
        }
    }

    private fun shareTextOnly(activity: Activity, caption: String) {
        runCatching {
            val intent = Intent(Intent.ACTION_SEND).apply {
                type = "text/plain"
                putExtra(Intent.EXTRA_TEXT, caption)
            }
            activity.startActivity(Intent.createChooser(intent, "Share Movie"))
        }.onFailure {
            Toast.makeText(activity, "Unable to open share sheet.", Toast.LENGTH_SHORT).show()
        }
    }
}
