package com.akmovieverse.app.network

import com.akmovieverse.app.BuildConfig
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import okhttp3.OkHttpClient
import okhttp3.Request
import org.json.JSONArray
import org.json.JSONObject
import org.json.JSONTokener
import java.util.concurrent.TimeUnit

data class MirrorResolution(
    val selectedUrl: String,
    val knownHosts: Set<String>,
    val isHealthy: Boolean
)

/**
 * Resolves the best available AkMovieVerse mirror by fetching remote `domains.json`
 * (if present) and pinging `/api/health` on each candidate with a 3-second timeout.
 */
object MirrorResolver {

    private val builtInMirrors = listOf(
        BuildConfig.PRIMARY_MIRROR,
        BuildConfig.BACKUP_MIRROR
    )

    private val healthClient = OkHttpClient.Builder()
        .connectTimeout(3, TimeUnit.SECONDS)
        .readTimeout(3, TimeUnit.SECONDS)
        .writeTimeout(3, TimeUnit.SECONDS)
        .callTimeout(3, TimeUnit.SECONDS)
        .followRedirects(true)
        .build()

    private val configClient = OkHttpClient.Builder()
        .connectTimeout(2500, TimeUnit.MILLISECONDS)
        .readTimeout(2500, TimeUnit.MILLISECONDS)
        .callTimeout(2500, TimeUnit.MILLISECONDS)
        .build()

    suspend fun resolveBestMirror(useDoh: Boolean = false): MirrorResolution = withContext(Dispatchers.IO) {
        val candidates = LinkedHashSet<String>()

        // 1. Try remote domains.json first
        fetchRemoteMirrors(useDoh).forEach { url ->
            normalizeUrl(url)?.let { candidates.add(it) }
        }

        // 2. Always append built-in mirrors as guaranteed fallbacks
        builtInMirrors.forEach { url ->
            normalizeUrl(url)?.let { candidates.add(it) }
        }

        val knownHosts = candidates.mapNotNull { extractHost(it) }.toSet()

        // 3. Ping /api/health on each mirror in order
        val client = DohClient.newClient(useDoh, timeoutSeconds = 3L)
        for (mirror in candidates) {
            if (isMirrorHealthy(mirror, client)) {
                return@withContext MirrorResolution(
                    selectedUrl = mirror,
                    knownHosts = knownHosts,
                    isHealthy = true
                )
            }
        }

        // 4. Fallback to primary mirror even if health checks timed out
        val fallback = normalizeUrl(BuildConfig.PRIMARY_MIRROR) ?: "https://akmovieverse.vercel.app"
        MirrorResolution(
            selectedUrl = fallback,
            knownHosts = knownHosts,
            isHealthy = false
        )
    }

    private fun fetchRemoteMirrors(useDoh: Boolean): List<String> {
        return try {
            val client = if (useDoh) DohClient.newClient(true, timeoutSeconds = 3L) else configClient
            val request = Request.Builder()
                .url(BuildConfig.REMOTE_DOMAINS_URL)
                .header("Accept", "application/json")
                .build()

            client.newCall(request).execute().use { response ->
                if (!response.isSuccessful) return emptyList()
                val body = response.body?.string()?.trim() ?: return emptyList()
                parseDomainsJson(body)
            }
        } catch (_: Exception) {
            emptyList()
        }
    }

    internal fun parseDomainsJson(raw: String): List<String> {
        val results = mutableListOf<String>()
        val parsed = runCatching { JSONTokener(raw).nextValue() }.getOrNull() ?: return results

        when (parsed) {
            is JSONArray -> {
                for (i in 0 until parsed.length()) {
                    parsed.optString(i).takeIf { it.isNotBlank() }?.let { results.add(it) }
                }
            }
            is JSONObject -> {
                parsed.optString("primary").takeIf { it.isNotBlank() }?.let { results.add(it) }
                listOf("mirrors", "domains", "urls").forEach { key ->
                    val arr = parsed.optJSONArray(key) ?: return@forEach
                    for (i in 0 until arr.length()) {
                        arr.optString(i).takeIf { it.isNotBlank() }?.let { results.add(it) }
                    }
                }
                parsed.optString("backup").takeIf { it.isNotBlank() }?.let { results.add(it) }
            }
        }
        return results
    }

    private fun isMirrorHealthy(baseUrl: String, client: OkHttpClient = healthClient): Boolean {
        return try {
            val healthUrl = "${baseUrl.trimEnd('/')}/api/health"
            val request = Request.Builder()
                .url(healthUrl)
                .header("Accept", "application/json")
                .build()

            client.newCall(request).execute().use { response ->
                if (!response.isSuccessful) return false
                val body = response.body?.string().orEmpty()
                if (body.isBlank()) return true
                val json = runCatching { JSONObject(body) }.getOrNull() ?: return true
                json.optBoolean("ok", true)
            }
        } catch (_: Exception) {
            false
        }
    }

    private fun normalizeUrl(raw: String): String? {
        val trimmed = raw.trim().trimEnd('/')
        if (trimmed.isEmpty()) return null
        return if (trimmed.startsWith("https://") || trimmed.startsWith("http://")) {
            trimmed
        } else {
            "https://$trimmed"
        }
    }

    private fun extractHost(url: String): String? {
        return runCatching { android.net.Uri.parse(url).host?.lowercase() }.getOrNull()
    }
}
