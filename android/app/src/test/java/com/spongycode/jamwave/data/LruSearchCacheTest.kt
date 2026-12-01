package com.spongycode.jamwave.data

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class LruSearchCacheTest {

    @Test
    fun `normalizes keys, expires after TTL, and evicts oldest entry`() {
        var clock = 1_000L
        val cache = LruSearchCache<String>(
            maxEntries = 2,
            ttlMs = 5_000L,
            nowMs = { clock },
        )

        cache.put("  Kesariya   Song ", "res1")
        assertEquals("res1", cache.get("kesariya song"))

        cache.put("second", "res2")
        // Touch first so "second" becomes LRU
        assertEquals("res1", cache.get("kesariya song"))
        cache.put("third", "res3")

        assertNull(cache.get("second"))
        assertEquals("res1", cache.get("kesariya song"))
        assertEquals("res3", cache.get("third"))

        // Advance beyond TTL
        clock = 7_000L
        assertNull(cache.get("third"))
    }
}
