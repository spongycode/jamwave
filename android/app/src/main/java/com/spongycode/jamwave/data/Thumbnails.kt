package com.spongycode.jamwave.data

import java.net.URI

/**
 * Artwork URLs come from other clients via the room state, so only YouTube image hosts are
 * loaded; anything else falls back to the video's standard YouTube thumbnail.
 */
object Thumbnails {

    fun fallbackUrl(videoId: String): String {
        val cleanId = videoId.filter { it.isLetterOrDigit() || it == '-' || it == '_' }
        return "https://i.ytimg.com/vi/$cleanId/mqdefault.jpg"
    }

    /** True for `https` URLs on `i.ytimg.com`, `*.ggpht.com`, or `*.googleusercontent.com`. */
    fun isAllowedUrl(url: String): Boolean {
        val uri = runCatching { URI(url.trim()) }.getOrNull() ?: return false
        if (!uri.scheme.equals("https", ignoreCase = true)) return false
        if (uri.rawUserInfo != null) return false
        val host = uri.host?.lowercase() ?: return false
        return host == "i.ytimg.com" ||
            host.endsWith(".ggpht.com") ||
            host.endsWith(".googleusercontent.com")
    }

    /** [url] if it is on an allowed host, otherwise the fallback thumbnail for [videoId]. */
    fun safeUrl(url: String?, videoId: String): String {
        val candidate = url?.trim().orEmpty()
        return if (candidate.isNotEmpty() && isAllowedUrl(candidate)) candidate else fallbackUrl(videoId)
    }
}
