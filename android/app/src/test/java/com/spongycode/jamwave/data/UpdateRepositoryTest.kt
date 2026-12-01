package com.spongycode.jamwave.data

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.File
import kotlin.io.path.createTempDirectory

class UpdateRepositoryTest {

    @Test
    fun `parseVersionManifest resolves relative apkUrl against server host`() {
        val raw = """
            {
              "latestVersionCode": 201,
              "latestVersionName": "0.2.1",
              "minRequiredVersionCode": 200,
              "apkUrl": "/downloads/jamwave-latest.apk",
              "sha256": "abc123",
              "sizeBytes": 12345,
              "notes": "Fix drift"
            }
        """.trimIndent()

        val parsed = UpdateRepository.parseVersionManifest(
            jsonText = raw,
            serverUrl = "wss://140-238-245-51.sslip.io",
        )
        assertNotNull(parsed)
        assertEquals("0.2.1", parsed?.latestVersionName)
        assertEquals(201, parsed?.latestVersionCode)
        assertEquals("https://140-238-245-51.sslip.io/downloads/jamwave-latest.apk", parsed?.apkUrl)
    }

    @Test
    fun `isUpdateAvailable and isForceUpdateRequired follow 0_y_z versionCode progression`() {
        val optionalPatch = AppVersionInfo(
            latestVersionCode = 201,
            latestVersionName = "0.2.1",
            minRequiredVersionCode = 200,
            apkUrl = "https://140-238-245-51.sslip.io/downloads/jamwave-latest.apk",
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
