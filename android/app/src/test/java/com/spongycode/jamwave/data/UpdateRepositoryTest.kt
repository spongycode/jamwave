package com.spongycode.jamwave.data

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.File
import kotlin.io.path.createTempDirectory

class UpdateRepositoryTest {

    private val sha = "7c7b2a7e726b2aefad4d2807fc4eb0b7ba635286c3cc236b3b2990d0aad19550"

    private fun manifest(apkUrl: String, sha256: String = sha) = """
        {
          "latestVersionCode": 201,
          "latestVersionName": "0.2.1",
          "minRequiredVersionCode": 200,
          "apkUrl": "$apkUrl",
          "sha256": "$sha256",
          "sizeBytes": 12345,
          "notes": "Fix drift"
        }
    """.trimIndent()

    @Test
    fun `parseVersionManifest resolves relative apkUrl against the web base url`() {
        val parsed = UpdateRepository.parseVersionManifest(
            jsonText = manifest("/downloads/jamwave-latest.apk"),
            webBaseUrl = "https://jamwave.pages.dev",
            allowedHost = "jamwave.pages.dev",
        )
        assertNotNull(parsed)
        assertEquals("0.2.1", parsed?.latestVersionName)
        assertEquals(201, parsed?.latestVersionCode)
        assertEquals("https://jamwave.pages.dev/downloads/jamwave-latest.apk", parsed?.apkUrl)

        val noSlash = UpdateRepository.parseVersionManifest(
            jsonText = manifest("downloads/jamwave-latest.apk"),
            webBaseUrl = "https://jamwave.pages.dev/",
            allowedHost = "jamwave.pages.dev",
        )
        assertEquals("https://jamwave.pages.dev/downloads/jamwave-latest.apk", noSlash?.apkUrl)
    }

    @Test
    fun `parseVersionManifest accepts an absolute https url on the web host`() {
        val parsed = UpdateRepository.parseVersionManifest(
            jsonText = manifest("https://JamWave.pages.dev/downloads/jamwave-latest.apk"),
            webBaseUrl = "https://jamwave.pages.dev",
            allowedHost = "jamwave.pages.dev",
        )
        assertNotNull(parsed)
    }

    @Test
    fun `parseVersionManifest rejects apk urls off the web host or without https`() {
        listOf(
            "http://jamwave.pages.dev/downloads/jamwave-latest.apk",
            "https://evil.example/downloads/jamwave-latest.apk",
            "https://jamwave.pages.dev.evil.example/jamwave.apk",
            "https://evil.pages.dev/jamwave.apk",
            "https://140-238-245-51.sslip.io/downloads/jamwave-latest.apk",
            "https://user@jamwave.pages.dev/jamwave.apk",
            "https://jamwave.pages.dev:8443/jamwave.apk",
            "ftp://jamwave.pages.dev/jamwave.apk",
        ).forEach { url ->
            val parsed = UpdateRepository.parseVersionManifest(
                jsonText = manifest(url),
                webBaseUrl = "https://jamwave.pages.dev",
                allowedHost = "jamwave.pages.dev",
            )
            assertNull(url, parsed)
        }
    }

    @Test
    fun `parseVersionManifest requires a valid sha256`() {
        listOf("", "   ", "abc123", sha.dropLast(1), sha.dropLast(1) + "z").forEach { bad ->
            val parsed = UpdateRepository.parseVersionManifest(
                jsonText = manifest("/downloads/jamwave-latest.apk", sha256 = bad),
                webBaseUrl = "https://jamwave.pages.dev",
                allowedHost = "jamwave.pages.dev",
            )
            assertNull("sha256='$bad'", parsed)
        }
        val upper = UpdateRepository.parseVersionManifest(
            jsonText = manifest("/downloads/jamwave-latest.apk", sha256 = sha.uppercase()),
            webBaseUrl = "https://jamwave.pages.dev",
            allowedHost = "jamwave.pages.dev",
        )
        assertEquals(sha, upper?.sha256)
    }

    @Test
    fun `parseVersionManifest returns null for malformed json`() {
        assertNull(UpdateRepository.parseVersionManifest("not json", "https://jamwave.pages.dev", "jamwave.pages.dev"))
    }

    @Test
    fun `isAllowedApkUrl only allows https on the exact host`() {
        assertTrue(UpdateRepository.isAllowedApkUrl("https://jamwave.pages.dev/a.apk", "jamwave.pages.dev"))
        assertTrue(UpdateRepository.isAllowedApkUrl("https://jamwave.pages.dev:443/a.apk", "jamwave.pages.dev"))
        assertFalse(UpdateRepository.isAllowedApkUrl("http://jamwave.pages.dev/a.apk", "jamwave.pages.dev"))
        assertFalse(UpdateRepository.isAllowedApkUrl("https://sub.jamwave.pages.dev/a.apk", "jamwave.pages.dev"))
        assertFalse(UpdateRepository.isAllowedApkUrl("/a.apk", "jamwave.pages.dev"))
        assertFalse(UpdateRepository.isAllowedApkUrl("", "jamwave.pages.dev"))
        assertFalse(UpdateRepository.isAllowedApkUrl("https://exa mple/a.apk", "jamwave.pages.dev"))
    }

    @Test
    fun `isDownloadSizeValid requires an exact match when sizeBytes is known`() {
        assertTrue(UpdateRepository.isDownloadSizeValid(totalRead = 100L, sizeBytes = 100L))
        assertFalse(UpdateRepository.isDownloadSizeValid(totalRead = 99L, sizeBytes = 100L))
        assertFalse(UpdateRepository.isDownloadSizeValid(totalRead = 101L, sizeBytes = 100L))
        assertTrue(UpdateRepository.isDownloadSizeValid(totalRead = 100L, sizeBytes = 0L))
        assertFalse(UpdateRepository.isDownloadSizeValid(totalRead = 0L, sizeBytes = 0L))
    }

    @Test
    fun `isUpdateAvailable and isForceUpdateRequired follow 0_y_z versionCode progression`() {
        val optionalPatch = AppVersionInfo(
            latestVersionCode = 201,
            latestVersionName = "0.2.1",
            minRequiredVersionCode = 200,
            apkUrl = "https://jamwave.pages.dev/downloads/jamwave-latest.apk",
        )
        assertTrue(UpdateRepository.isUpdateAvailable(optionalPatch, currentVersionCode = 200))
        assertFalse(UpdateRepository.isForceUpdateRequired(optionalPatch, currentVersionCode = 200))
        assertFalse(UpdateRepository.isUpdateAvailable(optionalPatch, currentVersionCode = 201))

        val breakingMinor = optionalPatch.copy(
            latestVersionCode = 300,
            latestVersionName = "0.3.0",
            minRequiredVersionCode = 300,
        )
        assertTrue(UpdateRepository.isForceUpdateRequired(breakingMinor, currentVersionCode = 201))
    }

    @Test
    fun `cleanupStaleUpdateApks removes leftover files in updates subdir only`() {
        val tempCache = createTempDirectory("jamwave_cache_test").toFile()
        try {
            val updatesDir = File(tempCache, "updates").apply { mkdirs() }
            val staleApk = File(updatesDir, "jamwave-200.apk").apply { writeText("apk") }
            val staleTmp = File(updatesDir, "jamwave-201.apk.tmp").apply { writeText("tmp") }
            val unrelatedFile = File(tempCache, "keep-me.txt").apply { writeText("keep") }

            UpdateRepository.cleanupStaleUpdateApks(tempCache)

            assertFalse(staleApk.exists())
            assertFalse(staleTmp.exists())
            assertTrue(unrelatedFile.exists())
        } finally {
            tempCache.deleteRecursively()
        }
    }

    @Test
    fun `computeFileSha256 matches known SHA-256 digest`() {
        val tempDir = createTempDirectory("jamwave_sha_test").toFile()
        try {
            val sample = File(tempDir, "sample.bin").apply { writeText("jamwave") }
            val sha = UpdateRepository.computeFileSha256(sample)
            // printf 'jamwave' | shasum -a 256
            assertEquals("7c7b2a7e726b2aefad4d2807fc4eb0b7ba635286c3cc236b3b2990d0aad19550", sha)
        } finally {
            tempDir.deleteRecursively()
        }
    }
}
