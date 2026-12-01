package com.spongycode.jamwave.data

import org.junit.Assert.assertEquals
import org.junit.Test

class UserPreferencesServerUrlTest {

    private val compiled = "https://compiled.example.org"
    private val remote = "https://remote.example.org"
    private val saved = "https://saved.example.org"

    private fun resolve(isDebug: Boolean, savedUrl: String?, cachedRemoteUrl: String?) =
        UserPreferences.resolveServerUrl(isDebug, savedUrl, cachedRemoteUrl, compiled)

    @Test
    fun `release uses the cached remote server, else the compiled default`() {
        assertEquals(remote, resolve(isDebug = false, savedUrl = null, cachedRemoteUrl = remote))
        assertEquals(compiled, resolve(isDebug = false, savedUrl = null, cachedRemoteUrl = null))
    }

    @Test
    fun `release ignores a user-saved server`() {
        assertEquals(remote, resolve(isDebug = false, savedUrl = saved, cachedRemoteUrl = remote))
        assertEquals(compiled, resolve(isDebug = false, savedUrl = saved, cachedRemoteUrl = null))
    }

    @Test
    fun `debug prefers the user-saved server`() {
        assertEquals(saved, resolve(isDebug = true, savedUrl = saved, cachedRemoteUrl = remote))
        assertEquals(saved, resolve(isDebug = true, savedUrl = "  $saved ", cachedRemoteUrl = null))
    }

    @Test
    fun `debug falls back to the cached remote server, then the compiled default`() {
        assertEquals(remote, resolve(isDebug = true, savedUrl = null, cachedRemoteUrl = remote))
        assertEquals(remote, resolve(isDebug = true, savedUrl = "  ", cachedRemoteUrl = remote))
        assertEquals(compiled, resolve(isDebug = true, savedUrl = null, cachedRemoteUrl = null))
    }

    @Test
    fun `debug treats a saved compiled or legacy default as no choice`() {
        assertEquals(remote, resolve(isDebug = true, savedUrl = compiled, cachedRemoteUrl = remote))
        assertEquals(
            remote,
            resolve(isDebug = true, savedUrl = "http://140.238.245.51:8000", cachedRemoteUrl = remote),
        )
    }

    @Test
    fun `an invalid cached remote value is ignored`() {
        assertEquals(compiled, resolve(isDebug = false, savedUrl = null, cachedRemoteUrl = "http://remote.example.org"))
        assertEquals(compiled, resolve(isDebug = false, savedUrl = null, cachedRemoteUrl = "garbage"))
        assertEquals(compiled, resolve(isDebug = true, savedUrl = null, cachedRemoteUrl = ""))
    }
}
