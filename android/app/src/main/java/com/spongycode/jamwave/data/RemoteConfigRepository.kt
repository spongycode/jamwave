package com.spongycode.jamwave.data

import android.util.Log
import com.spongycode.jamwave.BuildConfig
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import kotlinx.serialization.Serializable
import okhttp3.Request
import java.net.URI
import java.util.concurrent.TimeUnit

/** The project website's `/config.json`. Unknown keys are ignored so the file can grow. */
@Serializable
data class RemoteConfig(
    val syncServerUrl: String? = null,
)

/**
 * Looks up which sync server the app should use by default, from `/config.json` on the project
 * website ([BuildConfig.DEFAULT_WEB_URL]). This lets the server move (for example to a new IP
 * address) with only a website update, instead of a new app release.
 *
 * The response is only trusted when the final request (after any redirects) is https on exactly
 * [BuildConfig.DEFAULT_WEB_HOST], and `syncServerUrl` passes [normalizeSyncServerUrl]. Any failure
 * is silent: the caller keeps whatever server it already had. The last good value is cached by
 * [UserPreferences.saveRemoteServerUrl].
 */
object RemoteConfigRepository {

    private const val TAG = "RemoteConfig"
    private const val CONFIG_PATH = "/config.json"
    private const val TIMEOUT_SECONDS = 5L

    /** A config file is a few dozen bytes; anything much larger is not ours. */
    private const val MAX_BODY_BYTES = 16L * 1024

    private val client by lazy {
        OkHttpDownloader.sharedHttpClient.newBuilder()
            .connectTimeout(TIMEOUT_SECONDS, TimeUnit.SECONDS)
            .readTimeout(TIMEOUT_SECONDS, TimeUnit.SECONDS)
            .callTimeout(TIMEOUT_SECONDS, TimeUnit.SECONDS)
            .build()
    }

    /**
     * Fetches the advertised sync server URL, normalized to `https://host`. Returns null on any
     * network, host, parse or validation failure.
     */
    suspend fun fetchSyncServerUrl(): String? = withContext(Dispatchers.IO) {
        val base = BuildConfig.DEFAULT_WEB_URL.trim().trimEnd('/')
        val request = Request.Builder()
            .url("$base$CONFIG_PATH")
            .header("Cache-Control", "no-cache")
            .get()
            .build()
        try {
            client.newCall(request).execute().use { response ->
                val finalUrl = response.request.url
                if (!finalUrl.isHttps ||
                    !finalUrl.host.equals(BuildConfig.DEFAULT_WEB_HOST, ignoreCase = true)
                ) {
                    Log.d(TAG, "Ignoring config served from an unexpected host")
                    return@withContext null
                }
                if (!response.isSuccessful) {
                    Log.d(TAG, "Config fetch failed (HTTP ${response.code})")
                    return@withContext null
                }
                val body = response.peekBody(MAX_BODY_BYTES).string()
                parseSyncServerUrl(body).also {
                    if (it == null) Log.d(TAG, "Config has no valid syncServerUrl")
                }
            }
        } catch (ce: CancellationException) {
            throw ce
        } catch (e: Exception) {
            Log.d(TAG, "Config fetch failed: ${e.javaClass.simpleName}")
            null
        }
    }

    /** Parses `config.json` and returns its normalized `syncServerUrl`, or null if absent/invalid. */
    fun parseSyncServerUrl(jsonText: String): String? {
        val config = runCatching { protocolJson.decodeFromString<RemoteConfig>(jsonText) }.getOrNull()
            ?: return null
        return config.syncServerUrl?.let(::normalizeSyncServerUrl)
    }

    /**
     * Validates a sync server URL from remote config and normalizes it to `https://host` (lowercase
     * host, no trailing slash). Returns null unless the URL parses, uses `https`, has a non-empty
     * host, no user info, no port other than 443, a path that is empty or `/`, and no query or
     * fragment.
     */
    fun normalizeSyncServerUrl(raw: String): String? {
        val uri = runCatching { URI(raw.trim()) }.getOrNull() ?: return null
        if (!uri.scheme.equals("https", ignoreCase = true)) return null
        if (uri.rawUserInfo != null) return null
        if (uri.port != -1 && uri.port != 443) return null
        val host = uri.host?.takeIf { it.isNotBlank() } ?: return null
        val path = uri.rawPath.orEmpty()
        if (path.isNotEmpty() && path != "/") return null
        if (uri.rawQuery != null || uri.rawFragment != null) return null
        return "https://${host.lowercase()}"
    }
}
