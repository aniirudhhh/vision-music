package com.visionmusic.app.data

import android.content.Context
import android.content.Intent
import android.net.Uri
import android.os.Build
import android.provider.Settings
import androidx.core.content.FileProvider
import com.visionmusic.app.BuildConfig
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.contentOrNull
import kotlinx.serialization.json.jsonPrimitive
import kotlinx.serialization.json.longOrNull
import okhttp3.Request
import java.io.File
import java.io.FileOutputStream

data class AppReleaseInfo(
    val tagName: String,
    val versionName: String,
    val notes: String,
    val apkUrl: String,
    val apkSizeBytes: Long,
    val htmlUrl: String,
)

sealed interface UpdateCheckResult {
    data class Available(val release: AppReleaseInfo) : UpdateCheckResult
    data object UpToDate : UpdateCheckResult
    data class Error(val message: String) : UpdateCheckResult
}

/**
 * Lightweight GitHub Releases updater for `aniirudhhh/vision-music`.
 * Checks `/releases/latest`, compares semantic versions, streams APK downloads to
 * `cacheDir/updates/`, and hands off to Android's native package installer via FileProvider.
 */
object AppUpdater {
    private const val RELEASES_LIST_URL = "https://api.github.com/repos/aniirudhhh/vision-music/releases?per_page=30"
    private const val LATEST_RELEASE_URL = "https://api.github.com/repos/aniirudhhh/vision-music/releases/latest"
    private val json = Json { ignoreUnknownKeys = true }

    suspend fun checkForUpdate(): UpdateCheckResult = withContext(Dispatchers.IO) {
        runCatching {
            val req = Request.Builder()
                .url(RELEASES_LIST_URL)
                .header("Accept", "application/vnd.github+json")
                .header("User-Agent", "VISION-Music/${BuildConfig.VERSION_NAME}")
                .build()
            val bestFromList = YouTubeMusicClient.httpClient.newCall(req).execute().use { resp ->
                if (resp.code == 404) return@withContext UpdateCheckResult.UpToDate
                if (!resp.isSuccessful) return@use null
                val array = json.parseToJsonElement(resp.body.string()) as? JsonArray ?: return@use null
                val candidates = array.mapNotNull { it as? JsonObject }.mapNotNull { parseRelease(it) }
                candidates.maxWithOrNull { a, b -> compareVersions(a.versionName, b.versionName) }
            }
            if (bestFromList != null) {
                return@withContext if (isNewerVersion(bestFromList.versionName, BuildConfig.VERSION_NAME)) {
                    UpdateCheckResult.Available(bestFromList)
                } else {
                    UpdateCheckResult.UpToDate
                }
            }

            // Fallback to /releases/latest if list endpoint returned nothing usable
            val fallbackReq = Request.Builder()
                .url(LATEST_RELEASE_URL)
                .header("Accept", "application/vnd.github+json")
                .header("User-Agent", "VISION-Music/${BuildConfig.VERSION_NAME}")
                .build()
            YouTubeMusicClient.httpClient.newCall(fallbackReq).execute().use { resp ->
                if (resp.code == 404) return@withContext UpdateCheckResult.UpToDate
                if (!resp.isSuccessful) return@withContext UpdateCheckResult.Error("HTTP ${resp.code}")
                val root = json.parseToJsonElement(resp.body.string()) as? JsonObject
                    ?: return@withContext UpdateCheckResult.Error("Invalid response")
                val latest = parseRelease(root) ?: return@withContext UpdateCheckResult.UpToDate
                if (isNewerVersion(latest.versionName, BuildConfig.VERSION_NAME)) {
                    UpdateCheckResult.Available(latest)
                } else {
                    UpdateCheckResult.UpToDate
                }
            }
        }.getOrElse { UpdateCheckResult.Error(it.message ?: "Network error") }
    }

    private fun parseRelease(root: JsonObject): AppReleaseInfo? {
        val isDraft = root["draft"]?.jsonPrimitive?.contentOrNull?.toBooleanStrictOrNull() == true
        val isPrerelease = root["prerelease"]?.jsonPrimitive?.contentOrNull?.toBooleanStrictOrNull() == true
        if (isDraft || isPrerelease) return null

        val tag = root["tag_name"]?.jsonPrimitive?.contentOrNull?.trim().orEmpty()
        if (tag.isBlank()) return null
        val remoteVersion = tag.removePrefix("v").removePrefix("V").trim()
        if (remoteVersion.isBlank()) return null

        val assets = root["assets"] as? JsonArray ?: JsonArray(emptyList())
        val apkAsset = assets.mapNotNull { it as? JsonObject }.firstOrNull { obj ->
            obj["name"]?.jsonPrimitive?.contentOrNull?.endsWith(".apk", ignoreCase = true) == true
        }
        val apkUrl = apkAsset?.get("browser_download_url")?.jsonPrimitive?.contentOrNull.orEmpty()
        if (apkUrl.isBlank()) return null

        val apkSize = apkAsset?.get("size")?.jsonPrimitive?.longOrNull ?: 0L
        val notes = root["body"]?.jsonPrimitive?.contentOrNull.orEmpty().trim()
        val htmlUrl = root["html_url"]?.jsonPrimitive?.contentOrNull
            ?: "https://github.com/aniirudhhh/vision-music/releases"

        return AppReleaseInfo(
            tagName = tag,
            versionName = remoteVersion,
            notes = notes,
            apkUrl = apkUrl,
            apkSizeBytes = apkSize,
            htmlUrl = htmlUrl,
        )
    }

    suspend fun downloadAndInstall(
        context: Context,
        release: AppReleaseInfo,
        onProgress: (Float) -> Unit,
    ): String? = withContext(Dispatchers.IO) {
        val appCtx = context.applicationContext
        val updatesDir = File(appCtx.cacheDir, "updates").apply { mkdirs() }
        // Clean up any older cached APKs
        updatesDir.listFiles()?.forEach { runCatching { it.delete() } }

        val targetFile = File(updatesDir, "vision-music-${release.versionName}.apk")
        val error = runCatching {
            val req = Request.Builder()
                .url(release.apkUrl)
                .header("User-Agent", "VISION-Music/${BuildConfig.VERSION_NAME}")
                .build()
            YouTubeMusicClient.httpClient.newCall(req).execute().use { resp ->
                if (!resp.isSuccessful) error("Download failed (HTTP ${resp.code})")
                val body = resp.body
                val total = body.contentLength().takeIf { it > 0L } ?: release.apkSizeBytes
                var downloaded = 0L
                body.byteStream().use { input ->
                    FileOutputStream(targetFile).use { output ->
                        val buf = ByteArray(16 * 1024)
                        while (true) {
                            val read = input.read(buf)
                            if (read <= 0) break
                            output.write(buf, 0, read)
                            downloaded += read
                            if (total > 0L) {
                                onProgress((downloaded.toFloat() / total.toFloat()).coerceIn(0f, 1f))
                            }
                        }
                    }
                }
            }
            null
        }.getOrElse { it.message ?: "Download failed" }

        if (error != null) return@withContext error

        withContext(Dispatchers.Main) {
            launchInstaller(appCtx, targetFile)
        }
        null
    }

    private fun launchInstaller(context: Context, apkFile: File) {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O && !context.packageManager.canRequestPackageInstalls()) {
            val settingsIntent = Intent(
                Settings.ACTION_MANAGE_UNKNOWN_APP_SOURCES,
                Uri.parse("package:${context.packageName}"),
            ).apply {
                addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
            }
            runCatching { context.startActivity(settingsIntent) }
            return
        }
        val uri = FileProvider.getUriForFile(
            context,
            "${context.packageName}.fileprovider",
            apkFile,
        )
        val installIntent = Intent(Intent.ACTION_VIEW).apply {
            setDataAndType(uri, "application/vnd.android.package-archive")
            addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_GRANT_READ_URI_PERMISSION)
        }
        runCatching { context.startActivity(installIntent) }
    }

    internal fun compareVersions(a: String, b: String): Int {
        val aParts = a.split('.').mapNotNull { it.takeWhile(Char::isDigit).toIntOrNull() }
        val bParts = b.split('.').mapNotNull { it.takeWhile(Char::isDigit).toIntOrNull() }
        val maxLen = maxOf(aParts.size, bParts.size)
        for (i in 0 until maxLen) {
            val av = aParts.getOrElse(i) { 0 }
            val bv = bParts.getOrElse(i) { 0 }
            if (av != bv) return av.compareTo(bv)
        }
        return 0
    }

    internal fun isNewerVersion(remote: String, current: String): Boolean =
        compareVersions(remote, current) > 0
}
