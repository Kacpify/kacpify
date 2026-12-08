package com.kacpify.app.data.update

import android.content.Context
import android.content.Intent
import android.content.pm.PackageInfo
import android.content.pm.PackageManager
import android.net.Uri
import android.os.Build
import android.provider.Settings
import androidx.core.content.FileProvider
import com.google.gson.JsonParser
import com.kacpify.app.BuildConfig
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.withContext
import okhttp3.OkHttpClient
import okhttp3.Request
import java.io.File
import java.io.FileOutputStream
import java.io.IOException
import java.security.MessageDigest

/**
 * Pure-Kotlin semantic version comparator (unit-tested).
 * Handles leading "v", multi-digit segments (1.10.0 > 1.2.0), and "-debug" / "-beta" suffixes.
 */
object AppVersionComparator {
    fun normalize(raw: String): String =
        raw.trim().removePrefix("v").removePrefix("V").substringBefore("-").trim()

    fun parseParts(raw: String): List<Int> {
        val clean = normalize(raw)
        if (clean.isBlank()) return emptyList()
        return clean.split(".").mapNotNull { seg ->
            seg.takeWhile { it.isDigit() }.toIntOrNull()
        }
    }

    /**
     * Returns true iff [remoteVersion] is strictly newer than [currentVersion].
     */
    fun isNewer(remoteVersion: String, currentVersion: String): Boolean {
        val remoteParts = parseParts(remoteVersion)
        val currentParts = parseParts(currentVersion)
        if (remoteParts.isEmpty() || currentParts.isEmpty()) return false
        val maxLen = maxOf(remoteParts.size, currentParts.size)
        for (i in 0 until maxLen) {
            val r = remoteParts.getOrElse(i) { 0 }
            val c = currentParts.getOrElse(i) { 0 }
            if (r != c) return r > c
        }
        return false
    }
    /**
     * Picks the right APK asset for the currently installed flavor (`debug` vs `release`)
     * so `com.kacpify.app` never tries to install a `.debug` APK or vice versa.
     */
    fun selectBestApkAsset(
        assets: List<Pair<String, String>>,
        isDebugBuild: Boolean
    ): Pair<String, String>? {
        val apks = assets.filter { (name, url) ->
            name.endsWith(".apk", ignoreCase = true) && url.isNotBlank()
        }
        if (apks.isEmpty()) return null
        val preferredToken = if (isDebugBuild) "debug" else "release"
        return apks.firstOrNull { (name, _) -> name.contains(preferredToken, ignoreCase = true) }
            ?: apks.firstOrNull()
    }
}

data class AppUpdateRelease(
    val tagName: String,
    val versionName: String,
    val title: String,
    val changelog: String,
    val apkDownloadUrl: String,
    val apkSizeBytes: Long,
    val htmlUrl: String
)

sealed interface UpdateDownloadState {
    data object Idle : UpdateDownloadState
    data class Downloading(val progress: Float, val downloadedBytes: Long, val totalBytes: Long) : UpdateDownloadState
    data class ReadyToInstall(val apkFile: File, val signatureCompatible: Boolean = true) : UpdateDownloadState
    data class Error(val message: String) : UpdateDownloadState
}

sealed interface UpdateCheckResult {
    data class UpdateAvailable(val release: AppUpdateRelease) : UpdateCheckResult
    data object UpToDate : UpdateCheckResult
    data class Failed(val message: String) : UpdateCheckResult
}

/**
 * In-app auto-updater powered by GitHub Releases API (`Kacpify/kacpify`).
 * Downloads release APKs into app cache and launches Android's verified package installer via FileProvider.
 */
class AppUpdater(
    private val context: Context,
    private val httpClient: OkHttpClient
) {
    private val _downloadState = MutableStateFlow<UpdateDownloadState>(UpdateDownloadState.Idle)
    val downloadState: StateFlow<UpdateDownloadState> = _downloadState.asStateFlow()

    val currentVersionName: String
        get() = AppVersionComparator.normalize(BuildConfig.VERSION_NAME)

    private val latestReleaseApiUrl: String
        get() = "https://api.github.com/repos/${BuildConfig.GITHUB_OWNER}/${BuildConfig.GITHUB_REPO}/releases/latest"

    suspend fun checkForUpdate(): UpdateCheckResult = withContext(Dispatchers.IO) {
        try {
            val req = Request.Builder()
                .url(latestReleaseApiUrl)
                .header("Accept", "application/vnd.github+json")
                .header("User-Agent", "Kacpify-Android/${BuildConfig.VERSION_NAME}")
                .get()
                .build()

            httpClient.newCall(req).execute().use { resp ->
                if (resp.code == 404) return@withContext UpdateCheckResult.UpToDate
                if (!resp.isSuccessful) {
                    return@withContext UpdateCheckResult.Failed("GitHub check failed (HTTP ${resp.code})")
                }
                val raw = resp.body?.string().orEmpty()
                if (raw.isBlank()) return@withContext UpdateCheckResult.Failed("Empty response from GitHub")

                val root = JsonParser.parseString(raw).asJsonObject
                val tagName = root.get("tag_name")?.takeIf { !it.isJsonNull }?.asString.orEmpty()
                val version = AppVersionComparator.normalize(tagName)
                if (!AppVersionComparator.isNewer(version, currentVersionName)) {
                    return@withContext UpdateCheckResult.UpToDate
                }

                val assets = root.getAsJsonArray("assets")
                var chosenUrl = ""
                var chosenSize = 0L
                if (assets != null) {
                    val assetEntries = mutableListOf<Triple<String, String, Long>>()
                    for (el in assets) {
                        val obj = el.asJsonObject
                        val name = obj.get("name")?.takeIf { !it.isJsonNull }?.asString.orEmpty()
                        val dlUrl = obj.get("browser_download_url")?.takeIf { !it.isJsonNull }?.asString.orEmpty()
                        val size = obj.get("size")?.takeIf { !it.isJsonNull }?.asLong ?: 0L
                        if (name.endsWith(".apk", ignoreCase = true) && dlUrl.isNotBlank()) {
                            assetEntries.add(Triple(name, dlUrl, size))
                        }
                    }
                    val picked = AppVersionComparator.selectBestApkAsset(
                        assets = assetEntries.map { it.first to it.second },
                        isDebugBuild = BuildConfig.DEBUG
                    )
                    if (picked != null) {
                        chosenUrl = picked.second
                        chosenSize = assetEntries.firstOrNull { it.second == picked.second }?.third ?: 0L
                    }
                }

                if (chosenUrl.isBlank()) {
                    return@withContext UpdateCheckResult.UpToDate
                }

                val release = AppUpdateRelease(
                    tagName = tagName,
                    versionName = version,
                    title = root.get("name")?.takeIf { !it.isJsonNull }?.asString?.ifBlank { "Kacpify $tagName" }
                        ?: "Kacpify $tagName",
                    changelog = root.get("body")?.takeIf { !it.isJsonNull }?.asString?.trim().orEmpty(),
                    apkDownloadUrl = chosenUrl,
                    apkSizeBytes = chosenSize,
                    htmlUrl = root.get("html_url")?.takeIf { !it.isJsonNull }?.asString.orEmpty()
                )
                UpdateCheckResult.UpdateAvailable(release)
            }
        } catch (e: Throwable) {
            UpdateCheckResult.Failed(e.message ?: "Could not check for updates")
        }
    }

    suspend fun downloadUpdate(release: AppUpdateRelease): File? = withContext(Dispatchers.IO) {
        _downloadState.value = UpdateDownloadState.Downloading(0f, 0L, release.apkSizeBytes)
        try {
            val updatesDir = File(context.cacheDir, "updates").apply { mkdirs() }
            // Clean previous cached APKs so budget phones don't waste storage
            updatesDir.listFiles()?.forEach { old -> runCatching { old.delete() } }

            val safeName = "Kacpify-${release.versionName.replace(Regex("[^0-9A-Za-z._-]"), "_")}.apk"
            val targetFile = File(updatesDir, safeName)

            val req = Request.Builder()
                .url(release.apkDownloadUrl)
                .header("User-Agent", "Kacpify-Android/${BuildConfig.VERSION_NAME}")
                .get()
                .build()

            httpClient.newCall(req).execute().use { resp ->
                if (!resp.isSuccessful) {
                    throw IOException("Download failed (HTTP ${resp.code})")
                }
                val body = resp.body ?: throw IOException("Empty APK response")
                val totalBytes = body.contentLength().takeIf { it > 0L } ?: release.apkSizeBytes
                var downloaded = 0L
                val buf = ByteArray(16 * 1024)
                var lastEmitMs = 0L

                body.byteStream().use { input ->
                    FileOutputStream(targetFile).use { output ->
                        while (true) {
                            val read = input.read(buf)
                            if (read <= 0) break
                            output.write(buf, 0, read)
                            downloaded += read
                            val now = System.currentTimeMillis()
                            if (now - lastEmitMs >= 80L || (totalBytes > 0L && downloaded >= totalBytes)) {
                                lastEmitMs = now
                                val frac = if (totalBytes > 0L) (downloaded.toFloat() / totalBytes.toFloat()).coerceIn(0f, 1f) else 0f
                                _downloadState.value = UpdateDownloadState.Downloading(frac, downloaded, totalBytes)
                            }
                        }
                        output.flush()
                    }
                }
            }

            if (!targetFile.exists() || targetFile.length() < 100_000L) {
                throw IOException("Downloaded APK appears incomplete")
            }

            val sigOk = isApkSignatureCompatible(targetFile)
            _downloadState.value = UpdateDownloadState.ReadyToInstall(targetFile, signatureCompatible = sigOk)
            targetFile
        } catch (e: Throwable) {
            _downloadState.value = UpdateDownloadState.Error(e.message ?: "Download failed")
            null
        }
    }

    /**
     * Checks whether [apkFile] carries a signing certificate matching the currently installed Kacpify
     * package so we can detect one-time key migration cleanly BEFORE Android's opaque "App not installed".
     */
    @Suppress("DEPRECATION")
    fun isApkSignatureCompatible(apkFile: File): Boolean = runCatching {
        val pm = context.packageManager
        val flags = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.P) {
            PackageManager.GET_SIGNING_CERTIFICATES
        } else {
            PackageManager.GET_SIGNATURES
        }
        val installedInfo = pm.getPackageInfo(context.packageName, flags)
        val archiveInfo = pm.getPackageArchiveInfo(apkFile.absolutePath, flags) ?: return@runCatching true
        if (archiveInfo.packageName != context.packageName) return@runCatching true
        val installedDigests = extractCertSha256Set(installedInfo)
        val archiveDigests = extractCertSha256Set(archiveInfo)
        if (installedDigests.isEmpty() || archiveDigests.isEmpty()) return@runCatching true
        installedDigests.any { it in archiveDigests }
    }.getOrDefault(true)

    @Suppress("DEPRECATION")
    private fun extractCertSha256Set(info: PackageInfo): Set<String> {
        val sigs = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.P) {
            val signingInfo = info.signingInfo ?: return emptySet()
            if (signingInfo.hasMultipleSigners()) signingInfo.apkContentsSigners else signingInfo.signingCertificateHistory
        } else {
            info.signatures
        } ?: return emptySet()
        val md = MessageDigest.getInstance("SHA-256")
        return sigs.map { sig ->
            md.digest(sig.toByteArray()).joinToString(":") { b -> "%02X".format(b) }
        }.toSet()
    }

    fun launchUninstallCurrentApp(activityContext: Context) {
        val intent = Intent(Intent.ACTION_DELETE, Uri.parse("package:${context.packageName}"))
            .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
        runCatching { activityContext.startActivity(intent) }
    }

    fun resetDownloadState() {
        _downloadState.value = UpdateDownloadState.Idle
    }

    fun canInstallPackages(): Boolean {
        return if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
            context.packageManager.canRequestPackageInstalls()
        } else true
    }

    fun openInstallUnknownAppsSettings(activityContext: Context) {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
            val intent = Intent(
                Settings.ACTION_MANAGE_UNKNOWN_APP_SOURCES,
                Uri.parse("package:${context.packageName}")
            ).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
            runCatching { activityContext.startActivity(intent) }
        }
    }

    fun launchApkInstaller(activityContext: Context, apkFile: File): Boolean {
        return runCatching {
            val apkUri = FileProvider.getUriForFile(
                context,
                "${context.packageName}.fileprovider",
                apkFile
            )
            val intent = Intent(Intent.ACTION_VIEW).apply {
                setDataAndType(apkUri, "application/vnd.android.package-archive")
                addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
                addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
            }
            activityContext.startActivity(intent)
            true
        }.getOrDefault(false)
    }
}
