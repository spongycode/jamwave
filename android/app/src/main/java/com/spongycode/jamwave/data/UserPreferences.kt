package com.spongycode.jamwave.data

import android.content.Context
import android.content.SharedPreferences
import com.spongycode.jamwave.BuildConfig
import com.spongycode.jamwave.ui.ThemePreference
import com.spongycode.jamwave.ui.ThemeStyle
import org.json.JSONObject
import java.util.UUID

/**
 * Persists user identity and server configuration across app launches: the user-chosen server
 * (debug builds only) and the cached website-advertised default server (all builds).
 */
class UserPreferences(context: Context) {

    private val prefs: SharedPreferences =
        context.applicationContext.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)

    fun getOrCreateClientId(): String {
        val existing = prefs.getString(KEY_CLIENT_ID, null)
        if (!existing.isNullOrBlank()) return existing
        val created = UUID.randomUUID().toString()
        prefs.edit().putString(KEY_CLIENT_ID, created).apply()
        return created
    }

    fun getDisplayName(): String = prefs.getString(KEY_DISPLAY_NAME, "")?.trim().orEmpty()

    fun saveDisplayName(name: String) {
        prefs.edit().putString(KEY_DISPLAY_NAME, name.trim()).apply()
    }

    /**
     * The sync server to use by default, in order of precedence:
     * 1. Debug builds only: a server the user saved in the server field (the field is only shown in
     *    debug builds, so a server saved by an older version can't strand a release user).
     * 2. The last valid server advertised by the project website's `config.json`
     *    ([RemoteConfigRepository]), cached by [saveRemoteServerUrl]. Used in release builds too.
     * 3. [defaultUrl], the server compiled into the app.
     *
     * Other servers are still reachable through confirmed invite links, for that room only.
     */
    fun getServerUrl(defaultUrl: String): String = resolveServerUrl(
        isDebug = BuildConfig.DEBUG,
        savedUrl = prefs.getString(KEY_SERVER_URL, null),
        cachedRemoteUrl = prefs.getString(KEY_REMOTE_SERVER_URL, null),
        defaultUrl = defaultUrl,
    )

    /** Caches the website-advertised sync server. [url] must already be validated and normalized. */
    fun saveRemoteServerUrl(url: String) {
        prefs.edit().putString(KEY_REMOTE_SERVER_URL, url.trim()).apply()
    }

    fun saveServerUrl(url: String) {
        if (!BuildConfig.DEBUG) return
        prefs.edit().putString(KEY_SERVER_URL, url.trim()).apply()
    }

    fun getThemePreference(): ThemePreference {
        val raw = prefs.getString(KEY_THEME_PREFERENCE, null) ?: return ThemePreference.SYSTEM
        return ThemePreference.entries.firstOrNull { it.name == raw } ?: ThemePreference.SYSTEM
    }

    fun saveThemePreference(pref: ThemePreference) {
        prefs.edit().putString(KEY_THEME_PREFERENCE, pref.name).apply()
    }

    fun getThemeStyle(): ThemeStyle {
        val raw = prefs.getString(KEY_THEME_STYLE, null) ?: return ThemeStyle.ROSE
        return ThemeStyle.entries.firstOrNull { it.name == raw } ?: ThemeStyle.ROSE
    }

    fun saveThemeStyle(style: ThemeStyle) {
        prefs.edit().putString(KEY_THEME_STYLE, style.name).apply()
    }

    fun getHostToken(roomCode: String): String? {
        val raw = prefs.getString(KEY_HOST_TOKENS, null) ?: return null
        return runCatching {
            JSONObject(raw).optString(roomCode).takeIf { it.isNotBlank() }
        }.getOrNull()
    }

    fun saveHostToken(roomCode: String, token: String) {
        if (roomCode.isBlank() || token.isBlank()) return
        val json = runCatching {
            JSONObject(prefs.getString(KEY_HOST_TOKENS, null) ?: "{}")
        }.getOrElse { JSONObject() }
        json.put(roomCode, token)
        while (json.length() > 20) {
            val firstKey = json.keys().asSequence().firstOrNull() ?: break
            json.remove(firstKey)
        }
        prefs.edit().putString(KEY_HOST_TOKENS, json.toString()).apply()
    }

    fun getRecentRoomCodes(): List<String> {
        val raw = prefs.getString(KEY_RECENT_ROOMS, null) ?: return emptyList()
        return raw.split(",").map { it.trim() }.filter { it.length >= 3 }.take(10)
    }

    fun recordRoomCode(roomCode: String) {
        if (roomCode.length < 3) return
        val updated = (listOf(roomCode) + getRecentRoomCodes().filterNot { it == roomCode }).take(10)
        prefs.edit().putString(KEY_RECENT_ROOMS, updated.joinToString(",")).apply()
    }

    companion object {
        private const val PREFS_NAME = "jamwave_prefs"
        private const val KEY_CLIENT_ID = "client_id"
        private const val KEY_DISPLAY_NAME = "display_name"
        private const val KEY_SERVER_URL = "server_url"
        private const val KEY_REMOTE_SERVER_URL = "remote_server_url"
        private const val KEY_THEME_PREFERENCE = "theme_preference"
        private const val KEY_THEME_STYLE = "theme_style"
        private const val KEY_HOST_TOKENS = "host_tokens"
        private const val KEY_RECENT_ROOMS = "recent_rooms"
        private const val LEGACY_DEFAULT_SERVER_URL = "http://140.238.245.51:8000"

        /**
         * Pure precedence rule behind [getServerUrl]. A saved server equal to [defaultUrl] or the
         * legacy default is treated as "no choice made", since joining a room saves whatever the
         * field held, which is usually just the default.
         */
        internal fun resolveServerUrl(
            isDebug: Boolean,
            savedUrl: String?,
            cachedRemoteUrl: String?,
            defaultUrl: String,
        ): String {
            if (isDebug) {
                val saved = savedUrl?.trim()?.takeIf { it.isNotEmpty() }
                if (saved != null && saved != LEGACY_DEFAULT_SERVER_URL && saved != defaultUrl) {
                    return saved
                }
            }
            // Re-validated so a corrupt or hand-edited cache can't point the app somewhere odd.
            val remote = cachedRemoteUrl?.let(RemoteConfigRepository::normalizeSyncServerUrl)
            return remote ?: defaultUrl
        }
    }
}
