package com.spongycode.jamwave.data

import android.content.Context
import android.content.Intent
import android.net.Uri
import android.provider.Settings
import androidx.core.content.FileProvider
import com.spongycode.jamwave.BuildConfig
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import kotlinx.serialization.Serializable
import okhttp3.Request
import java.io.File
import java.io.FileOutputStream
import java.security.MessageDigest
import java.util.concurrent.TimeUnit
import java.util.concurrent.atomic.AtomicBoolean

@Serializable
data class AppVersionInfo(
    val latestVersionCode: Int,
    val latestVersionName: String,
    val minRequiredVersionCode: Int = 1,
    val apkUrl: String = "",
    val sha256: String = "",
    val sizeBytes: Long = 0L,
    val notes: String = "",
)

/**
 * Self-hosted in-app APK updater backed by `/version.json` and `/downloads/{apk}`.
 * Stores downloaded APKs strictly inside `cacheDir/updates/` and removes them automatically
 * on startup, cancellation, integrity failure, or before starting a new download.
 */
object UpdateRepository {

    private const val UPDATES_SUBDIR = "updates"
    private const val BUFFER_BYTES = 16 * 1024

    private val isDownloading = AtomicBoolean(false)

    private val downloadClient by lazy {
        OkHttpDownloader.sharedHttpClient.newBuilder()
            .connectTimeout(15, TimeUnit.SECONDS)
            .readTimeout(90, TimeUnit.SECONDS)
            .callTimeout(5, TimeUnit.MINUTES)
            .build()
    }

    fun isUpdateAvailable(info: AppVersionInfo, currentVersionCode: Int): Boolean =
        info.latestVersionCode > currentVersionCode && info.apkUrl.isNotBlank()

    fun isForceUpdateRequired(info: AppVersionInfo, currentVersionCode: Int): Boolean =
        isUpdateAvailable(info, currentVersionCode) && info.minRequiredVersionCode > currentVersionCode

    fun resolveApkDownloadUrl(serverUrl: String, rawApkUrl: String): String {
        val trimmed = rawApkUrl.trim()
        if (trimmed.isEmpty()) return ""
        if (trimmed.startsWith("http://", ignoreCase = true) ||
            trimmed.startsWith("https://", ignoreCase = true)
        ) {
            return trimmed
        }
        val base = DeepLinkParser.normalizeHttpBaseUrl(serverUrl).trimEnd('/')
        return if (trimmed.startsWith("/")) "$base$trimmed" else "$base/$trimmed"
    }

    fun parseVersionManifest(jsonText: String, serverUrl: String): AppVersionInfo? {
        val parsed = runCatching { protocolJson.decodeFromString<AppVersionInfo>(jsonText) }.getOrNull()
            ?: return null
        val resolvedUrl = resolveApkDownloadUrl(serverUrl, parsed.apkUrl)
        return parsed.copy(apkUrl = resolvedUrl)
    }

    fun cleanupStaleUpdateApks(cacheDir: File) {
        if (isDownloading.get()) return
        val updatesDir = File(cacheDir, UPDATES_SUBDIR)
        if (!updatesDir.exists()) return
        updatesDir.listFiles()?.forEach { file ->
            runCatching { file.delete() }
        }
    }

    suspend fun checkForUpdate(
        serverUrl: String,
        webBaseUrl: String = BuildConfig.DEFAULT_WEB_URL,
    ): Result<AppVersionInfo> = withContext(Dispatchers.IO) {
        val bases = listOf(webBaseUrl, serverUrl)
            .mapNotNull { candidate ->
                candidate.trim().takeIf { it.isNotEmpty() }
                    ?.let { DeepLinkParser.normalizeHttpBaseUrl(it).trimEnd('/') }
            }
            .distinct()

        var lastFailure: Throwable = IllegalStateException("No update endpoint configured")
        for (base in bases) {
            val request = Request.Builder()
                .url("$base/version.json")
                .header("Cache-Control", "no-cache")
                .get()
                .build()
            try {
                OkHttpDownloader.sharedHttpClient.newCall(request).execute().use { response ->
                    if (!response.isSuccessful) {
                        lastFailure = IllegalStateException("Version check failed (HTTP ${response.code})")
                        return@use
                    }
                    val body = response.body?.string().orEmpty()
                    val parsed = parseVersionManifest(body, base)
                    if (parsed != null) {
                        return@withContext Result.success(parsed)
                    }
                    lastFailure = IllegalStateException("Invalid version manifest")
                }
            } catch (ce: CancellationException) {
                throw ce
            } catch (e: Exception) {
                lastFailure = e
            }
        }
        Result.failure(lastFailure)
    }

    suspend fun downloadApk(
        cacheDir: File,
        info: AppVersionInfo,
        onProgress: (Float) -> Unit,
    ): Result<File> = withContext(Dispatchers.IO) {
        if (info.apkUrl.isBlank()) {
            return@withContext Result.failure(IllegalStateException("No APK URL configured"))
        }
        if (!isDownloading.compareAndSet(false, true)) {
            return@withContext Result.failure(IllegalStateException("Download already in progress"))
        }

        val updatesDir = File(cacheDir, UPDATES_SUBDIR).apply { mkdirs() }
        // Clear any leftover files before beginning a fresh download.
        updatesDir.listFiles()?.forEach { runCatching { it.delete() } }

        val tmpFile = File(updatesDir, "jamwave-${info.latestVersionCode}.apk.tmp")
        val targetFile = File(updatesDir, "jamwave-${info.latestVersionCode}.apk")
        val request = Request.Builder().url(info.apkUrl).get().build()

        try {
            downloadClient.newCall(request).execute().use { response ->
                if (!response.isSuccessful) {
                    return@withContext Result.failure(
                        IllegalStateException("APK download failed (HTTP ${response.code})"),
                    )
                }
                val body = response.body
                    ?: return@withContext Result.failure(IllegalStateException("Empty APK response"))
                val expectedBytes = body.contentLength().takeIf { it > 0L } ?: info.sizeBytes
                val digest = MessageDigest.getInstance("SHA-256")
                var totalRead = 0L
                val buffer = ByteArray(BUFFER_BYTES)

                body.byteStream().use { input ->
                    FileOutputStream(tmpFile).use { output ->
                        while (true) {
                            val read = input.read(buffer)
                            if (read == -1) break
                            output.write(buffer, 0, read)
                            digest.update(buffer, 0, read)
                            totalRead += read
                            if (expectedBytes > 0L) {
                                onProgress((totalRead.toFloat() / expectedBytes.toFloat()).coerceIn(0f, 1f))
                            }
                        }
                        output.fd.sync()
                    }
                }

                if (totalRead <= 0L) {
                    tmpFile.delete()
                    return@withContext Result.failure(IllegalStateException("Downloaded APK is empty"))
                }

                val actualSha = digest.digest().joinToString("") { "%02x".format(it) }
                if (info.sha256.isNotBlank() && !actualSha.equals(info.sha256.trim(), ignoreCase = true)) {
                    tmpFile.delete()
                    return@withContext Result.failure(
                        IllegalStateException("Update file verification failed"),
                    )
                }

                if (targetFile.exists()) targetFile.delete()
                if (!tmpFile.renameTo(targetFile)) {
                    tmpFile.copyTo(targetFile, overwrite = true)
                    tmpFile.delete()
                }
                onProgress(1f)
                Result.success(targetFile)
            }
        } catch (ce: CancellationException) {
            runCatching { tmpFile.delete() }
            throw ce
        } catch (e: Exception) {
            runCatching { tmpFile.delete() }
            Result.failure(e)
        } finally {
            isDownloading.set(false)
        }
    }

    fun computeFileSha256(file: File): String {
        val digest = MessageDigest.getInstance("SHA-256")
        val buffer = ByteArray(BUFFER_BYTES)
        file.inputStream().use { input ->
            while (true) {
                val read = input.read(buffer)
                if (read == -1) break
                digest.update(buffer, 0, read)
            }
        }
        return digest.digest().joinToString("") { "%02x".format(it) }
    }

    fun canInstallPackages(context: Context): Boolean =
        context.packageManager.canRequestPackageInstalls()

    fun createManageUnknownSourcesIntent(context: Context): Intent =
        Intent(
            Settings.ACTION_MANAGE_UNKNOWN_APP_SOURCES,
            Uri.parse("package:${context.packageName}"),
        )

    fun createInstallApkIntent(context: Context, apkFile: File): Intent {
        val apkUri = FileProvider.getUriForFile(
            context,
            "${context.packageName}.fileprovider",
            apkFile,
        )
        return Intent(Intent.ACTION_VIEW).apply {
            setDataAndType(apkUri, "application/vnd.android.package-archive")
            addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
            addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
        }
    }
}
