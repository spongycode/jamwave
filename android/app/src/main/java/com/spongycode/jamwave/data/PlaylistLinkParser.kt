package com.spongycode.jamwave.data

import java.net.URI
import java.net.URLDecoder

/**
 * A YouTube / YouTube Music playlist reference recognised from a search query.
 *
 * [fetchUrl] is what NewPipeExtractor should open: the canonical playlist page, or the
 * original watch link for mixes (`RD...`), which are only resolvable around a seed video.
 */
data class PlaylistLink(
    val playlistId: String,
    val fetchUrl: String,
)

/**
 * Recognises playlist links pasted into search: any YouTube URL with a `list=` param
 * (youtube.com/playlist, music.youtube.com/playlist, watch?v=..&list=.., youtu.be/..?list=..)
 * and bare playlist ids (`PL`, `OLAK5uy_`, `RD`, `UU`, `FL`). Private lists (`LL`, `WL`) are skipped.
 */
object PlaylistLinkParser {

    private val BARE_ID_PREFIXES = listOf("PL", "OLAK5uy_", "RD", "UU", "FL")
    private val PRIVATE_IDS = setOf("LL", "WL", "LM")
    private val ID_CHARS = Regex("^[A-Za-z0-9_-]+$")
    private const val MIN_BARE_ID_LENGTH = 12
    private const val MAX_ID_LENGTH = 128

    fun parse(raw: String?): PlaylistLink? {
        val trimmed = raw?.trim().orEmpty()
        if (trimmed.isEmpty() || trimmed.any { it.isWhitespace() }) return null

        if (looksLikeUrl(trimmed)) return parseUrl(trimmed)

        if (!isValidId(trimmed)) return null
        if (trimmed.length < MIN_BARE_ID_LENGTH) return null
        if (BARE_ID_PREFIXES.none { trimmed.startsWith(it) }) return null
        return PlaylistLink(playlistId = trimmed, fetchUrl = canonicalUrl(trimmed))
    }

    fun canonicalUrl(playlistId: String): String = "https://www.youtube.com/playlist?list=$playlistId"

    private fun parseUrl(raw: String): PlaylistLink? {
        val withScheme = if (raw.contains("://")) raw else "https://$raw"
        val uri = try {
            URI(withScheme)
        } catch (_: Exception) {
            return null
        }
        val scheme = uri.scheme?.lowercase()
        if (scheme != "http" && scheme != "https") return null
        val host = uri.host?.lowercase()?.removePrefix("www.") ?: return null
        if (!isYouTubeHost(host)) return null

        val query = parseQuery(uri.rawQuery)
        val listId = query["list"]?.trim().orEmpty()
        if (!isValidId(listId)) return null

        val videoId = query["v"]?.trim()?.takeIf { isValidId(it) }
            ?: if (host == "youtu.be") {
                uri.path.orEmpty().split('/').firstOrNull { it.isNotBlank() }?.takeIf { isValidId(it) }
            } else {
                null
            }

        val fetchUrl = if (listId.startsWith("RD") && videoId != null) {
            "https://www.youtube.com/watch?v=$videoId&list=$listId"
        } else {
            canonicalUrl(listId)
        }
        return PlaylistLink(playlistId = listId, fetchUrl = fetchUrl)
    }

    private fun isValidId(id: String): Boolean =
        id.length in 2..MAX_ID_LENGTH && ID_CHARS.matches(id) && id !in PRIVATE_IDS

    private fun looksLikeUrl(value: String): Boolean {
        val lower = value.lowercase()
        return lower.startsWith("http://") ||
            lower.startsWith("https://") ||
            lower.contains("youtube.com/") ||
            lower.contains("youtu.be/")
    }

    private fun isYouTubeHost(host: String): Boolean =
        host == "youtube.com" ||
            host == "m.youtube.com" ||
            host == "music.youtube.com" ||
            host == "youtu.be"

    private fun parseQuery(rawQuery: String?): Map<String, String> {
        if (rawQuery.isNullOrBlank()) return emptyMap()
        val map = mutableMapOf<String, String>()
        for (pair in rawQuery.split('&')) {
            val idx = pair.indexOf('=')
            if (idx <= 0) continue
            val key = pair.substring(0, idx).lowercase()
            val value = try {
                URLDecoder.decode(pair.substring(idx + 1), "UTF-8")
            } catch (_: Exception) {
                pair.substring(idx + 1)
            }
            if (key !in map) map[key] = value
        }
        return map
    }
}
