package com.spongycode.jamwave.data

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class RemoteConfigRepositoryTest {

    private fun normalize(raw: String) = RemoteConfigRepository.normalizeSyncServerUrl(raw)

    @Test
    fun `accepts https and normalizes to scheme plus host`() {
        assertEquals("https://sync.example.org", normalize("https://sync.example.org"))
        assertEquals("https://sync.example.org", normalize("https://sync.example.org/"))
        assertEquals("https://sync.example.org", normalize("  HTTPS://Sync.Example.ORG  "))
        assertEquals("https://sync.example.org", normalize("https://sync.example.org:443"))
        assertEquals("https://1-2-3-4.sslip.io", normalize("https://1-2-3-4.sslip.io"))
    }

    @Test
    fun `rejects non-https schemes`() {
        assertNull(normalize("http://sync.example.org"))
        assertNull(normalize("ws://sync.example.org"))
        assertNull(normalize("wss://sync.example.org"))
        assertNull(normalize("ftp://sync.example.org"))
        assertNull(normalize("sync.example.org"))
    }

    @Test
    fun `rejects user info`() {
        assertNull(normalize("https://user@sync.example.org"))
        assertNull(normalize("https://user:pass@sync.example.org"))
    }

    @Test
    fun `rejects ports other than 443`() {
        assertNull(normalize("https://sync.example.org:8443"))
        assertNull(normalize("https://sync.example.org:80"))
    }

    @Test
    fun `rejects a path`() {
        assertNull(normalize("https://sync.example.org/api"))
        assertNull(normalize("https://sync.example.org//"))
    }

    @Test
    fun `rejects query and fragment`() {
        assertNull(normalize("https://sync.example.org?x=1"))
        assertNull(normalize("https://sync.example.org/?x=1"))
        assertNull(normalize("https://sync.example.org#frag"))
        assertNull(normalize("https://sync.example.org?"))
    }

    @Test
    fun `rejects garbage and missing host`() {
        assertNull(normalize(""))
        assertNull(normalize("   "))
        assertNull(normalize("not a url"))
        assertNull(normalize("https://"))
        assertNull(normalize("https:///path"))
        assertNull(normalize("https:sync.example.org"))
        assertNull(normalize("https://exa mple.org"))
    }

    @Test
    fun `parseSyncServerUrl reads and validates config json`() {
        assertEquals(
            "https://sync.example.org",
            RemoteConfigRepository.parseSyncServerUrl("""{"syncServerUrl": "https://sync.example.org/"}"""),
        )
        assertEquals(
            "https://sync.example.org",
            RemoteConfigRepository.parseSyncServerUrl(
                """{"syncServerUrl": "https://sync.example.org", "somethingNew": 1}""",
            ),
        )
        assertNull(RemoteConfigRepository.parseSyncServerUrl("""{"syncServerUrl": "http://sync.example.org"}"""))
        assertNull(RemoteConfigRepository.parseSyncServerUrl("""{}"""))
        assertNull(RemoteConfigRepository.parseSyncServerUrl("""{"syncServerUrl": 42}"""))
        assertNull(RemoteConfigRepository.parseSyncServerUrl("<html>not json</html>"))
        assertNull(RemoteConfigRepository.parseSyncServerUrl(""))
    }
}
