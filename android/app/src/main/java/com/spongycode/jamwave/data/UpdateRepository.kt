package com.spongycode.jamwave.data

import android.content.Context
import android.content.Intent
import android.content.pm.PackageInfo
import android.content.pm.PackageManager
import android.net.Uri
import android.os.Build
import android.provider.Settings
import androidx.core.content.FileProvider
import androidx.core.content.pm.PackageInfoCompat
import com.spongycode.jamwave.BuildConfig
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.awaitCancellation
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import kotlinx.serialization.Serializable
import okhttp3.Request
import java.io.File
import java.io.FileOutputStream
import java.net.URI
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
 * Self-hosted in-app APK updater backed by `/version.json` and `/downloads/{apk}` on the
 * project website ([BuildConfig.DEFAULT_WEB_URL]), never on the user's sync server.
 * A manifest is only accepted with an https APK URL on [BuildConfig.DEFAULT_WEB_HOST] and a
 * SHA-256; the download must match that hash and size, and the APK must be this app, signed with
 * the installed app's certificate(s), at the advertised version code.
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

    /** Resolves a relative `apkUrl` against [webBaseUrl]; absolute URLs are returned as-is. */
    fun resolveApkDownloadUrl(
        rawApkUrl: String,
        webBaseUrl: String = BuildConfig.DEFAULT_WEB_URL,
    ): String {
        val trimmed = rawApkUrl.trim()
        if (trimmed.isEmpty()) return ""
        if (trimmed.contains("://")) return trimmed
        val base = webBaseUrl.trim().trimEnd('/')
        return if (trimmed.startsWith("/")) "$base$trimmed" else "$base/$trimmed"
    }

    /** True only for an `https` URL on [allowedHost] (default port, no user info). */
    fun isAllowedApkUrl(url: String, allowedHost: String = BuildConfig.DEFAULT_WEB_HOST): Boolean {
        val uri = runCatching { URI(url.trim()) }.getOrNull() ?: return false
        if (!uri.scheme.equals("https", ignoreCase = true)) return false
        if (uri.rawUserInfo != null) return false
        if (uri.port != -1 && uri.port != 443) return false
        val host = uri.host ?: return false
        return host.equals(allowedHost.trim(), ignoreCase = true)
    }

    /** A SHA-256 hex digest: exactly 64 hex characters. */
    fun isValidSha256(value: String): Boolean {
        val trimmed = value.trim()
        return trimmed.length == 64 && trimmed.all { it in '0'..'9' || it in 'a'..'f' || it in 'A'..'F' }
    }

    /** The download must not be empty and, when the manifest gives a size, must match it exactly. */
    fun isDownloadSizeValid(totalRead: Long, sizeBytes: Long): Boolean =
        totalRead > 0L && (sizeBytes <= 0L || totalRead == sizeBytes)

    /**
     * Parses `version.json`, resolving a relative `apkUrl` against [webBaseUrl]. Returns null when
     * the JSON is malformed, the sha256 is missing/invalid, or the APK URL is not https on
     * [allowedHost].
     */
    fun parseVersionManifest(
        jsonText: String,
        webBaseUrl: String = BuildConfig.DEFAULT_WEB_URL,
        allowedHost: String = BuildConfig.DEFAULT_WEB_HOST,
    ): AppVersionInfo? {
        val parsed = runCatching { protocolJson.decodeFromString<AppVersionInfo>(jsonText) }.getOrNull()
            ?: return null
        val resolvedUrl = resolveApkDownloadUrl(parsed.apkUrl, webBaseUrl)
        if (!isAllowedApkUrl(resolvedUrl, allowedHost)) return null
        if (!isValidSha256(parsed.sha256)) return null
        return parsed.copy(apkUrl = resolvedUrl, sha256 = parsed.sha256.trim().lowercase())
    }

    fun cleanupStaleUpdateApks(cacheDir: File) {
        if (isDownloading.get()) return
        val updatesDir = File(cacheDir, UPDATES_SUBDIR)
        if (!updatesDir.exists()) return
        updatesDir.listFiles()?.forEach { file ->
            runCatching { file.delete() }
        }
    }

    suspend fun checkForUpdate(): Result<AppVersionInfo> = withContext(Dispatchers.IO) {
        val base = BuildConfig.DEFAULT_WEB_URL.trim().trimEnd('/')
        val request = Request.Builder()
            .url("$base/version.json")
            .header("Cache-Control", "no-cache")
            .get()
            .build()
        try {
            OkHttpDownloader.sharedHttpClient.newCall(request).execute().use { response ->
                if (!response.isSuccessful) {
                    return@withContext Result.failure(
                        IllegalStateException("Version check failed (HTTP ${response.code})"),
                    )
                }
                val body = response.body?.string().orEmpty()
                val parsed = parseVersionManifest(body, base)
                    ?: return@withContext Result.failure(IllegalStateException("Invalid version manifest"))
                Result.success(parsed)
            }
        } catch (ce: CancellationException) {
            throw ce
        } catch (e: Exception) {
            Result.failure(e)
        }
    }

    /**
     * Downloads, hash/size-checks, and signature-checks the update APK. Uses only
     * [Context.getApplicationContext], so callers may pass an Activity. Cancelling the calling
     * coroutine cancels the HTTP call and deletes the partial file.
     */
    suspend fun downloadApk(
        context: Context,
        info: AppVersionInfo,
        onProgress: (Float) -> Unit,
    ): Result<File> = withContext(Dispatchers.IO) {
        val appContext = context.applicationContext
        if (!isAllowedApkUrl(info.apkUrl)) {
            return@withContext Result.failure(IllegalStateException("Update URL is not trusted"))
        }
        if (!isValidSha256(info.sha256)) {
            return@withContext Result.failure(IllegalStateException("Update is missing its checksum"))
        }
        if (!isDownloading.compareAndSet(false, true)) {
            return@withContext Result.failure(IllegalStateException("Download already in progress"))
        }

        val updatesDir = File(appContext.cacheDir, UPDATES_SUBDIR).apply { mkdirs() }
        // Clear any leftover files before beginning a fresh download.
        updatesDir.listFiles()?.forEach { runCatching { it.delete() } }

        val tmpFile = File(updatesDir, "jamwave-${info.latestVersionCode}.apk.tmp")
        val targetFile = File(updatesDir, "jamwave-${info.latestVersionCode}.apk")
        val request = Request.Builder().url(info.apkUrl).get().build()
        val call = downloadClient.newCall(request)

        try {
            coroutineScope {
                // Blocking reads don't see coroutine cancellation; cancel the call from a sibling.
                val cancelWatcher = launch {
                    try {
                        awaitCancellation()
                    } finally {
                        call.cancel()
                    }
                }
                try {
                    call.execute().use { response ->
                        if (!response.isSuccessful) {
                            return@coroutineScope Result.failure(
                                IllegalStateException("APK download failed (HTTP ${response.code})"),
                            )
                        }
                        val body = response.body
                            ?: return@coroutineScope Result.failure(IllegalStateException("Empty APK response"))
                        val expectedBytes = body.contentLength().takeIf { it > 0L } ?: info.sizeBytes
                        val digest = MessageDigest.getInstance("SHA-256")
                        var totalRead = 0L
                        val buffer = ByteArray(BUFFER_BYTES)

                        body.byteStream().use { input ->
                            FileOutputStream(tmpFile).use { output ->
                                while (true) {
                                    ensureActive()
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
                        ensureActive()

                        if (!isDownloadSizeValid(totalRead, info.sizeBytes)) {
                            tmpFile.delete()
                            return@coroutineScope Result.failure(
                                IllegalStateException("Update file verification failed"),
                            )
                        }

                        val actualSha = digest.digest().joinToString("") { "%02x".format(it) }
                        if (!actualSha.equals(info.sha256.trim(), ignoreCase = true)) {
                            tmpFile.delete()
                            return@coroutineScope Result.failure(
                                IllegalStateException("Update file verification failed"),
                            )
                        }

                        val packageError = verifyApkPackage(appContext, tmpFile, info.latestVersionCode)
                        if (packageError != null) {
                            tmpFile.delete()
                            return@coroutineScope Result.failure(IllegalStateException(packageError))
                        }

                        if (targetFile.exists()) targetFile.delete()
                        if (!tmpFile.renameTo(targetFile)) {
                            tmpFile.copyTo(targetFile, overwrite = true)
                            tmpFile.delete()
                        }
                        onProgress(1f)
                        Result.success(targetFile)
                    }
                } finally {
                    cancelWatcher.cancel()
                }
            }
        } catch (ce: CancellationException) {
            runCatching { tmpFile.delete() }
            runCatching { targetFile.delete() }
            throw ce
        } catch (e: Exception) {
            runCatching { tmpFile.delete() }
            Result.failure(e)
        } finally {
            isDownloading.set(false)
        }
    }

    /**
     * Checks that [apkFile] is this app ([Context.getPackageName]), signed with exactly the
     * installed app's signing certificate(s), at [expectedVersionCode].
     * Returns null when it passes, or a user-facing error message.
     */
    fun verifyApkPackage(context: Context, apkFile: File, expectedVersionCode: Int): String? {
        val failure = "Update file verification failed"
        val pm = context.packageManager
        val archive = getArchivePackageInfo(pm, apkFile.absolutePath) ?: return failure
        if (archive.packageName != context.packageName) return failure
        if (PackageInfoCompat.getLongVersionCode(archive) != expectedVersionCode.toLong()) return failure

        val installed = runCatching { getInstalledPackageInfo(pm, context.packageName) }.getOrNull()
            ?: return failure
        val archiveSigners = signerDigests(archive)
        val installedSigners = signerDigests(installed)
        if (archiveSigners.isEmpty() || archiveSigners != installedSigners) return failure
        return null
    }

    @Suppress("DEPRECATION")
    private fun getArchivePackageInfo(pm: PackageManager, path: String): PackageInfo? {
        val flags = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.P) {
            PackageManager.GET_SIGNING_CERTIFICATES
        } else {
            PackageManager.GET_SIGNATURES
        }
        return pm.getPackageArchiveInfo(path, flags)
    }

    @Suppress("DEPRECATION")
    private fun getInstalledPackageInfo(pm: PackageManager, packageName: String): PackageInfo {
        val flags = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.P) {
            PackageManager.GET_SIGNING_CERTIFICATES
        } else {
            PackageManager.GET_SIGNATURES
        }
        return pm.getPackageInfo(packageName, flags)
    }

    /** SHA-256 digests of the APK's current signing certificate(s). */
    @Suppress("DEPRECATION")
    private fun signerDigests(info: PackageInfo): Set<String> {
        val signatures = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.P) {
            info.signingInfo?.apkContentsSigners
        } else {
            info.signatures
        }
        return signatures.orEmpty().mapTo(mutableSetOf()) { sig ->
            MessageDigest.getInstance("SHA-256").digest(sig.toByteArray())
                .joinToString("") { "%02x".format(it) }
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
