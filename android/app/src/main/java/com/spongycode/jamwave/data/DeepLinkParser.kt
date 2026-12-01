package com.spongycode.jamwave.data

import com.spongycode.jamwave.BuildConfig
import java.net.URI
import java.net.URLDecoder
import java.net.URLEncoder

data class DeepLinkInvite(
    val roomCode: String,
    val serverUrl: String? = null,
)

/**
 * Parses JamWave room invite links (`jamwave://join/<CODE>` or `https://<host>/join/<CODE>`)
 * and builds shareable HTTP invite URLs decoupled cleanly from the WebSocket sync host.
 *
 * A sync server taken from a link (`?server=` or a non-web invite host) must be https; links
 * naming any other server are rejected. Callers must still ask the user before joining a
 * link-supplied server that differs from the current one.
 */
object DeepLinkParser {

    fun parseRoomInviteUri(
        rawUri: String?,
        webHosts: Set<String> = setOf(BuildConfig.DEFAULT_WEB_HOST.lowercase()),
    ): DeepLinkInvite? {
        val trimmed = rawUri?.trim().orEmpty()
        if (trimmed.isEmpty()) return null

        val uri = try {
            URI(trimmed)
        } catch (_: Exception) {
            return null
        }

        val scheme = uri.scheme?.lowercase() ?: return null
        val query = parseQueryParams(uri.rawQuery)
        val segments = (uri.path ?: "")
            .split('/')
            .filter { it.isNotBlank() }

        return when (scheme) {
            "jamwave" -> {
                val host = uri.host?.lowercase()
                val rawCode = when {
                    host == "join" || host == "room" -> segments.firstOrNull() ?: query["code"]
                    segments.firstOrNull()?.equals("join", ignoreCase = true) == true ->
                        segments.getOrNull(1) ?: query["code"]
                    else -> null
                }
                val code = sanitizeRoomCode(rawCode) ?: return null
                val customServer = query["server"]?.takeIf { it.isNotBlank() }
                    ?.let { httpsServerOrNull(it) ?: return null }
                DeepLinkInvite(roomCode = code, serverUrl = customServer)
            }
            "http", "https" -> {
                if (segments.firstOrNull()?.equals("join", ignoreCase = true) != true) {
                    return null
                }
                val rawCode = segments.getOrNull(1) ?: query["code"]
                val code = sanitizeRoomCode(rawCode) ?: return null
                val authority = uri.authority?.takeIf { it.isNotBlank() } ?: return null
                val host = uri.host?.lowercase().orEmpty()
                val customServer = query["server"]?.takeIf { it.isNotBlank() }
                val resolvedServer = when {
                    customServer != null -> httpsServerOrNull(customServer) ?: return null
                    host in webHosts || host.endsWith(".pages.dev") -> null
                    else -> httpsServerOrNull("$scheme://$authority") ?: return null
                }
                DeepLinkInvite(roomCode = code, serverUrl = resolvedServer)
            }
            else -> null
        }
    }

    fun buildShareInviteUrl(
        serverUrl: String,
        roomCode: String,
        fallbackBaseUrl: String = BuildConfig.DEFAULT_SERVER_URL,
        webBaseUrl: String = "",
        defaultServerUrl: String = BuildConfig.DEFAULT_SERVER_URL,
    ): String {
        val cleanCode = sanitizeRoomCode(roomCode) ?: roomCode.trim().uppercase()
        val syncBase = normalizeHttpBaseUrl(serverUrl, fallbackBaseUrl)
        val webBase = webBaseUrl.trim().trimEnd('/')
        if (webBase.isEmpty()) {
            return "$syncBase/join/$cleanCode"
        }
        val defaultSync = normalizeHttpBaseUrl(defaultServerUrl, fallbackBaseUrl)
        val baseUrl = "$webBase/join/$cleanCode"
        return if (!syncBase.equals(defaultSync, ignoreCase = true) &&
            !syncBase.equals(webBase, ignoreCase = true)
        ) {
            "$baseUrl?server=${URLEncoder.encode(syncBase, "UTF-8")}"
        } else {
            baseUrl
        }
    }

    fun normalizeHttpBaseUrl(
        serverUrl: String,
        fallbackBaseUrl: String = BuildConfig.DEFAULT_SERVER_URL,
    ): String {
        val rawBase = serverUrl.trim().ifEmpty { fallbackBaseUrl }.trimEnd('/')
        return when {
            rawBase.startsWith("wss://", ignoreCase = true) ->
                "https://" + rawBase.removePrefix("wss://")
            rawBase.startsWith("ws://", ignoreCase = true) ->
                "http://" + rawBase.removePrefix("ws://")
            rawBase.startsWith("https://", ignoreCase = true) ||
                rawBase.startsWith("http://", ignoreCase = true) -> rawBase
            else -> "http://$rawBase"
        }
    }

    /**
     * Normalizes a link-supplied sync server (`wss://` becomes `https://`) and returns it only if
     * it is `https` with a host and no user info; otherwise null.
     */
    fun httpsServerOrNull(raw: String): String? {
        val trimmed = raw.trim()
        if (trimmed.isEmpty()) return null
        val normalized = normalizeHttpBaseUrl(trimmed)
        if (!normalized.startsWith("https://", ignoreCase = true)) return null
        val uri = try {
            URI(normalized)
        } catch (_: Exception) {
            return null
        }
        if (uri.host.isNullOrBlank() || uri.rawUserInfo != null) return null
        return normalized
    }

    private fun sanitizeRoomCode(raw: String?): String? {
        if (raw.isNullOrBlank()) return null
        val cleaned = raw.trim().uppercase().filter { it.isLetterOrDigit() }
        return cleaned.takeIf { it.length in 3..8 }
    }

    private fun parseQueryParams(rawQuery: String?): Map<String, String> {
        if (rawQuery.isNullOrBlank()) return emptyMap()
        val map = mutableMapOf<String, String>()
        for (pair in rawQuery.split('&')) {
            val idx = pair.indexOf('=')
            if (idx <= 0) continue
            val key = decodePart(pair.substring(0, idx)).lowercase()
            val value = decodePart(pair.substring(idx + 1))
            if (key.isNotBlank()) map[key] = value
        }
        return map
    }

    private fun decodePart(value: String): String {
        return try {
            URLDecoder.decode(value, "UTF-8")
        } catch (_: Exception) {
            value
        }
    }
}
