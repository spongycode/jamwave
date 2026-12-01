package com.spongycode.jamwave.data

/**
 * Thread-safe bounded LRU cache for normalized search queries with TTL expiry.
 */
class LruSearchCache<T>(
    private val maxEntries: Int = 25,
    private val ttlMs: Long = 10 * 60 * 1000L,
    private val nowMs: () -> Long = { System.currentTimeMillis() },
) {
    private data class Entry<T>(val value: T, val expiresAtMs: Long)

    private val map = object : LinkedHashMap<String, Entry<T>>(maxEntries + 1, 0.75f, true) {
        override fun removeEldestEntry(eldest: MutableMap.MutableEntry<String, Entry<T>>?): Boolean {
            return size > maxEntries
        }
    }

    @Synchronized
    fun get(rawQuery: String): T? {
        val key = normalizeKey(rawQuery)
        if (key.isEmpty()) return null
        val entry = map[key] ?: return null
        if (nowMs() >= entry.expiresAtMs) {
            map.remove(key)
            return null
        }
        return entry.value
    }

    @Synchronized
    fun put(rawQuery: String, value: T) {
        val key = normalizeKey(rawQuery)
        if (key.isEmpty()) return
        map[key] = Entry(value = value, expiresAtMs = nowMs() + ttlMs)
    }

    @Synchronized
    fun clear() {
        map.clear()
    }

    private fun normalizeKey(raw: String): String =
        raw.trim().lowercase().replace(Regex("\\s+"), " ")
}
