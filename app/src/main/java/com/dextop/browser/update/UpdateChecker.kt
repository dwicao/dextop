package com.dextop.browser.update

import android.content.Context
import android.content.Intent
import androidx.core.content.FileProvider
import com.dextop.browser.BuildConfig
import kotlinx.coroutines.Dispatchers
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

    private val VERSION_URLS = listOf(
        "https://github.com/dwicao/dextop/releases/latest/download/version.json",
        "https://raw.githubusercontent.com/dwicao/dextop/main/version.json"
    )

    fun parseVersionJson(jsonText: String): RemoteVersionInfo? {
        val obj = runCatching { JSONObject(jsonText) }.getOrNull() ?: return null
        val versionName = obj.optString("versionName").trim()
        val versionCode = obj.optInt("versionCode", -1)
        val apkUrl = obj.optString("apkUrl").trim()
        if (versionName.isEmpty() || versionCode <= 0 || apkUrl.isEmpty()) {
            return null
        }
        return RemoteVersionInfo(
            versionName = versionName,
            versionCode = versionCode,
            tag = obj.optString("tag", "v$versionName").trim(),
            apkUrl = apkUrl,
            sha256Url = obj.optString("sha256Url", "").trim(),
            releaseNotes = obj.optString("releaseNotes", "").trim(),
            publishedAt = obj.optString("publishedAt", "").trim(),
            geckoviewVersion = obj.optString("geckoviewVersion", "").trim()
        )
    }

    fun isUpdateAvailable(
        currentVersionCode: Int,
        currentVersionName: String,
        remote: RemoteVersionInfo
    ): Boolean {
        if (remote.versionCode > currentVersionCode) return true
        if (remote.versionCode < currentVersionCode) return false
        return compareSemver(remote.versionName, currentVersionName) > 0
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
        for (endpoint in VERSION_URLS) {
            val raw = fetchText(endpoint) ?: continue
            val parsed = parseVersionJson(raw)
            if (parsed != null) return@withContext parsed
        }
        null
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
        if (sha256Url.isBlank()) return@withContext true
        val rawSha = fetchText(sha256Url) ?: return@withContext true
        val expected = parseExpectedSha256(rawSha) ?: return@withContext true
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
        var conn: HttpURLConnection? = null
        return runCatching {
            conn = (URL(rawUrl).openConnection() as HttpURLConnection).apply {
                instanceFollowRedirects = true
                connectTimeout = 10_000
                readTimeout = 10_000
                setRequestProperty("Accept", "application/json,text/plain,*/*")
                setRequestProperty("Cache-Control", "no-cache")
            }
            if (conn!!.responseCode !in 200..299) return@runCatching null
            conn!!.inputStream.bufferedReader().use { it.readText() }
        }.getOrNull().also {
            runCatching { conn?.disconnect() }
        }
    }
}
