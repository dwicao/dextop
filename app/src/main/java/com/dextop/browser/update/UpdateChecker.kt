package com.dextop.browser.update

import android.content.Context
import android.content.Intent
import androidx.core.content.FileProvider
import com.dextop.browser.BuildConfig
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.async
import kotlinx.coroutines.awaitAll
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.withContext
import org.json.JSONObject
import java.io.File
import java.io.FileInputStream
import java.net.HttpURLConnection
import java.net.URL
import java.security.MessageDigest

data class RemoteVersionInfo(
    val versionName: String,
    val versionCode: Int,
    val tag: String,
    val apkUrl: String,
    val sha256Url: String,
    val releaseNotes: String,
    val publishedAt: String,
    val geckoviewVersion: String = ""
)

/**
 * Checks GitHub Releases / version.json for newer Dextop APK builds and prepares FileProvider installation.
 */
object UpdateChecker {

    private const val PREFS_NAME = "dextop_updater_prefs"
    private const val KEY_LAST_CHECK_MS = "last_check_ms"
    private const val CHECK_INTERVAL_MS = 12L * 60L * 60L * 1000L

    private const val GITHUB_LATEST_RELEASE_API =
        "https://api.github.com/repos/dwicao/dextop/releases/latest"

    private val VERSION_URLS = listOf(
        "https://github.com/dwicao/dextop/releases/latest/download/version.json",
        "https://raw.githubusercontent.com/dwicao/dextop/main/version.json"
    )

    private val ALLOWED_UPDATE_HOSTS = setOf(
        "github.com",
        "api.github.com",
        "raw.githubusercontent.com",
        "objects.githubusercontent.com",
        "release-assets.githubusercontent.com"
    )

    fun isTrustedUpdateUrl(rawUrl: String?): Boolean {
        if (rawUrl.isNullOrBlank()) return false
        return runCatching {
            val uri = java.net.URI(rawUrl.trim())
            if (!uri.scheme.equals("https", ignoreCase = true)) return@runCatching false
            val host = uri.host?.lowercase() ?: return@runCatching false
            ALLOWED_UPDATE_HOSTS.any { host == it || host.endsWith(".$it") }
        }.getOrDefault(false)
    }

    fun parseVersionJson(jsonText: String): RemoteVersionInfo? {
        val obj = runCatching { JSONObject(jsonText) }.getOrNull() ?: return null
        val versionName = obj.optString("versionName").trim()
        val versionCode = obj.optInt("versionCode", -1)
        val apkUrl = obj.optString("apkUrl").trim()
        val sha256Url = obj.optString("sha256Url", "").trim()
        if (versionName.isEmpty() || versionCode <= 0 || !isTrustedUpdateUrl(apkUrl)) {
            return null
        }
        if (sha256Url.isNotEmpty() && !isTrustedUpdateUrl(sha256Url)) {
            return null
        }
        return RemoteVersionInfo(
            versionName = versionName,
            versionCode = versionCode,
            tag = obj.optString("tag", "v$versionName").trim(),
            apkUrl = apkUrl,
            sha256Url = sha256Url,
            releaseNotes = obj.optString("releaseNotes", "").trim(),
            publishedAt = obj.optString("publishedAt", "").trim(),
            geckoviewVersion = obj.optString("geckoviewVersion", "").trim()
        )
    }

    /**
     * Parses `/repos/{owner}/{repo}/releases/latest` as a resilient fallback when `version.json`
     * metadata lags behind the actual published release tag and APK assets.
     */
    fun parseGitHubReleaseApiJson(jsonText: String): RemoteVersionInfo? {
        val obj = runCatching { JSONObject(jsonText) }.getOrNull() ?: return null
        if (obj.optBoolean("draft", false)) return null
        val tag = obj.optString("tag_name").trim()
        val versionName = tag.removePrefix("v").trim()
        if (tag.isEmpty() || versionName.isEmpty()) return null

        val assets = obj.optJSONArray("assets") ?: return null
        var apkUrl = ""
        var sha256Url = ""
        var versionJsonAssetUrl = ""
        for (i in 0 until assets.length()) {
            val asset = assets.optJSONObject(i) ?: continue
            val name = asset.optString("name").trim()
            val url = asset.optString("browser_download_url").trim()
            if (!isTrustedUpdateUrl(url)) continue
            when {
                name.endsWith(".apk", ignoreCase = true) && apkUrl.isEmpty() -> apkUrl = url
                name.endsWith(".sha256", ignoreCase = true) && sha256Url.isEmpty() -> sha256Url = url
                name.equals("version.json", ignoreCase = true) -> versionJsonAssetUrl = url
            }
        }
        if (apkUrl.isEmpty()) return null

        return RemoteVersionInfo(
            versionName = versionName,
            versionCode = 0,
            tag = tag,
            apkUrl = apkUrl,
            sha256Url = sha256Url,
            releaseNotes = obj.optString("body", "").trim().ifBlank { versionJsonAssetUrl },
            publishedAt = obj.optString("published_at", "").trim().take(10),
            geckoviewVersion = ""
        )
    }

    fun pickNewestRemoteVersion(candidates: List<RemoteVersionInfo>): RemoteVersionInfo? {
        if (candidates.isEmpty()) return null
        return candidates.maxWithOrNull { a, b ->
            val semverCmp = compareSemver(a.versionName, b.versionName)
            if (semverCmp != 0) semverCmp else a.versionCode.compareTo(b.versionCode)
        }
    }

    fun isUpdateAvailable(
        currentVersionCode: Int,
        currentVersionName: String,
        remote: RemoteVersionInfo
    ): Boolean {
        val semverCmp = compareSemver(remote.versionName, currentVersionName)
        if (remote.versionCode > 0) {
            if (remote.versionCode > currentVersionCode) return true
            if (remote.versionCode < currentVersionCode) return false
        }
        return semverCmp > 0
    }

    fun compareSemver(a: String, b: String): Int {
        val partsA = a.removePrefix("v").split('.').map { it.substringBefore('-').toIntOrNull() ?: 0 }
        val partsB = b.removePrefix("v").split('.').map { it.substringBefore('-').toIntOrNull() ?: 0 }
        val maxLen = maxOf(partsA.size, partsB.size)
        for (i in 0 until maxLen) {
            val va = partsA.getOrElse(i) { 0 }
            val vb = partsB.getOrElse(i) { 0 }
            if (va != vb) return va.compareTo(vb)
        }
        return 0
    }

    fun parseExpectedSha256(rawText: String): String? {
        val match = Regex("\\b([a-fA-F0-9]{64})\\b").find(rawText) ?: return null
        return match.groupValues[1].lowercase()
    }

    fun computeFileSha256(file: File): String {
        val digest = MessageDigest.getInstance("SHA-256")
        FileInputStream(file).use { input ->
            val buf = ByteArray(16 * 1024)
            while (true) {
                val read = input.read(buf)
                if (read <= 0) break
                digest.update(buf, 0, read)
            }
        }
        return digest.digest().joinToString("") { "%02x".format(it) }
    }

    fun shouldRunPeriodicCheck(context: Context, nowMs: Long = System.currentTimeMillis()): Boolean {
        val prefs = context.applicationContext.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
        val last = prefs.getLong(KEY_LAST_CHECK_MS, 0L)
        return nowMs - last >= CHECK_INTERVAL_MS
    }

    fun markChecked(context: Context, nowMs: Long = System.currentTimeMillis()) {
        val prefs = context.applicationContext.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
        prefs.edit().putLong(KEY_LAST_CHECK_MS, nowMs).apply()
    }

    suspend fun fetchRemoteVersion(): RemoteVersionInfo? = withContext(Dispatchers.IO) {
        // All three endpoints are independent; fetching serially cost up to 3x TLS
        // handshakes (each with 10s+10s timeouts) before any parsing could start.
        val fetched = coroutineScope {
            (VERSION_URLS + GITHUB_LATEST_RELEASE_API).map { endpoint ->
                async(Dispatchers.IO) { endpoint to fetchText(endpoint) }
            }.awaitAll()
        }
        val candidates = mutableListOf<RemoteVersionInfo>()
        for ((endpoint, raw) in fetched) {
            if (endpoint == GITHUB_LATEST_RELEASE_API || raw == null) continue
            parseVersionJson(raw)?.let { candidates += it }
        }

        val apiRaw = fetched.firstOrNull { it.first == GITHUB_LATEST_RELEASE_API }?.second
        if (apiRaw != null) {
            parseGitHubReleaseApiJson(apiRaw)?.let { apiInfo ->
                val matchingMetadata = candidates.firstOrNull {
                    compareSemver(it.versionName, apiInfo.versionName) == 0
                }
                candidates += if (matchingMetadata != null) {
                    matchingMetadata.copy(
                        apkUrl = apiInfo.apkUrl,
                        sha256Url = apiInfo.sha256Url.ifBlank { matchingMetadata.sha256Url }
                    )
                } else {
                    apiInfo
                }
            }
        }

        pickNewestRemoteVersion(candidates)
    }

    suspend fun checkForUpdate(): RemoteVersionInfo? {
        val remote = fetchRemoteVersion() ?: return null
        return if (isUpdateAvailable(BuildConfig.VERSION_CODE, BuildConfig.VERSION_NAME, remote)) {
            remote
        } else {
            null
        }
    }

    suspend fun verifyDownloadedApk(apkFile: File, sha256Url: String): Boolean = withContext(Dispatchers.IO) {
        if (!isTrustedUpdateUrl(sha256Url)) return@withContext false
        val rawSha = fetchText(sha256Url) ?: return@withContext false
        val expected = parseExpectedSha256(rawSha) ?: return@withContext false
        val actual = runCatching { computeFileSha256(apkFile) }.getOrNull() ?: return@withContext false
        actual.equals(expected, ignoreCase = true)
    }

    fun buildApkInstallIntent(context: Context, apkFile: File): Intent {
        val contentUri = FileProvider.getUriForFile(
            context,
            "${context.packageName}.fileprovider",
            apkFile
        )
        return Intent(Intent.ACTION_VIEW).apply {
            setDataAndType(contentUri, "application/vnd.android.package-archive")
            addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_GRANT_READ_URI_PERMISSION)
        }
    }

    private fun fetchText(rawUrl: String): String? {
        return runCatching {
            val conn = (URL(rawUrl).openConnection() as HttpURLConnection).apply {
                instanceFollowRedirects = true
                connectTimeout = 10_000
                readTimeout = 10_000
                setRequestProperty("Accept", "application/vnd.github+json,application/json,text/plain,*/*")
                setRequestProperty("Cache-Control", "no-cache")
                setRequestProperty("User-Agent", "Dextop-Updater/${BuildConfig.VERSION_NAME}")
            }
            if (conn.responseCode !in 200..299) return@runCatching null
            // Closing the stream returns the connection to the pool for reuse;
            // disconnect() would force a fresh TCP+TLS handshake on the next fetch.
            conn.inputStream.bufferedReader().use { it.readText() }
        }.getOrNull()
    }
}
