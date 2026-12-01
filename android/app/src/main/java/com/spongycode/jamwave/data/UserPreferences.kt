package com.spongycode.jamwave.data

import android.content.Context
import android.content.SharedPreferences
import java.util.UUID

/**
 * Persists user identity and server configuration across app launches.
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

    fun getServerUrl(defaultUrl: String): String {
        val saved = prefs.getString(KEY_SERVER_URL, null)?.trim()?.takeIf { it.isNotEmpty() }
        if (saved == null || saved == LEGACY_DEFAULT_SERVER_URL) {
            return defaultUrl
        }
        return saved
    }

    fun saveServerUrl(url: String) {
        prefs.edit().putString(KEY_SERVER_URL, url.trim()).apply()
    }

    private companion object {
        const val PREFS_NAME = "jamwave_prefs"
        const val KEY_CLIENT_ID = "client_id"
        const val KEY_DISPLAY_NAME = "display_name"
        const val KEY_SERVER_URL = "server_url"
        const val LEGACY_DEFAULT_SERVER_URL = "http://140.238.245.51:8000"
    }
}
