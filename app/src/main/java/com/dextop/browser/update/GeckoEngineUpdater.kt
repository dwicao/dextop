package com.dextop.browser.update

import android.content.Context
import com.dextop.browser.BuildConfig
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.async
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.withContext
import java.net.HttpURLConnection
import java.net.URL

enum class GeckoEngineChannel(val label: String, val metadataUrl: String) {
    RELEASE(
        label = "Release (geckoview-omni)",
        metadataUrl = "https://maven.mozilla.org/maven2/org/mozilla/geckoview/geckoview-omni/maven-metadata.xml"
    ),
    NIGHTLY(
        label = "Nightly (geckoview-nightly)",
        metadataUrl = "https://maven.mozilla.org/maven2/org/mozilla/geckoview/geckoview-nightly-arm64-v8a/maven-metadata.xml"
    );

    companion object {
        fun fromStored(raw: String?): GeckoEngineChannel =
            entries.firstOrNull { it.name.equals(raw, ignoreCase = true) } ?: RELEASE
    }
}

data class EngineUpdateReport(
    val bundledGeckoVersion: String,
    val bundledFirefoxVersion: String,
    val channel: GeckoEngineChannel,
    val upstreamGeckoVersion: String?,
    val remoteAppInfo: RemoteVersionInfo?,
    val hasAppApkUpdate: Boolean,
    val hasUpstreamEngineUpdate: Boolean
)

/**
 * Checks bundled GeckoView vs Mozilla Maven upstream builds and GitHub Dextop APK releases.
 * Because Android forbids hot-swapping unsigned native libxul.so binaries inside a signed APK,
 * engine upgrades install seamlessly in-app whenever a newer signed Dextop+GeckoView APK is published.
 */
object GeckoEngineUpdater {

    private const val PREFS_NAME = "dextop_engine_updater"
    private const val KEY_CHANNEL = "engine_channel"
    const val WORKFLOW_DISPATCH_URL =
        "https://github.com/dwicao/dextop/actions/workflows/update-geckoview.yml"

    fun getSelectedChannel(context: Context): GeckoEngineChannel {
        val prefs = context.applicationContext.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
        return GeckoEngineChannel.fromStored(prefs.getString(KEY_CHANNEL, null))
    }

    fun setSelectedChannel(context: Context, channel: GeckoEngineChannel) {
        val prefs = context.applicationContext.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
        prefs.edit().putString(KEY_CHANNEL, channel.name).apply()
    }

    private val RELEASE_TAG_REGEX = Regex("<release>([^<]+)</release>")
    private val LATEST_TAG_REGEX = Regex("<latest>([^<]+)</latest>")
    private val VERSION_TAG_REGEX = Regex("<version>([^<]+)</version>")

    fun parseMavenLatestVersion(xmlText: String): String? {
        val releaseMatch = RELEASE_TAG_REGEX.find(xmlText)?.groupValues?.getOrNull(1)?.trim()
        if (!releaseMatch.isNullOrBlank()) return releaseMatch
        val latestMatch = LATEST_TAG_REGEX.find(xmlText)?.groupValues?.getOrNull(1)?.trim()
        if (!latestMatch.isNullOrBlank()) return latestMatch
        return VERSION_TAG_REGEX.findAll(xmlText).lastOrNull()?.groupValues?.getOrNull(1)?.trim()
    }

    fun compareGeckoViewVersions(a: String?, b: String?): Int {
        if (a.isNullOrBlank() && b.isNullOrBlank()) return 0
        if (a.isNullOrBlank()) return -1
        if (b.isNullOrBlank()) return 1
        val partsA = a.trim().split('.').map { it.toLongOrNull() ?: 0L }
        val partsB = b.trim().split('.').map { it.toLongOrNull() ?: 0L }
        val maxLen = maxOf(partsA.size, partsB.size)
        for (i in 0 until maxLen) {
            val va = partsA.getOrElse(i) { 0L }
            val vb = partsB.getOrElse(i) { 0L }
            if (va != vb) return va.compareTo(vb)
        }
        return 0
    }

    suspend fun fetchUpstreamGeckoVersion(channel: GeckoEngineChannel): String? =
        withContext(Dispatchers.IO) {
            runCatching {
                val conn = (URL(channel.metadataUrl).openConnection() as HttpURLConnection).apply {
                    instanceFollowRedirects = true
                    connectTimeout = 10_000
                    readTimeout = 10_000
                    setRequestProperty("Accept", "application/xml,text/xml,*/*")
                    setRequestProperty("Cache-Control", "no-cache")
                }
                if (conn.responseCode !in 200..299) return@runCatching null
                val xml = conn.inputStream.bufferedReader().use { it.readText() }
                parseMavenLatestVersion(xml)
            }.getOrNull()
        }

    suspend fun checkEngineAndAppStatus(context: Context): EngineUpdateReport {
        val channel = getSelectedChannel(context)
        val (upstreamGecko, remoteApp) = coroutineScope {
            val upstreamDeferred = async(Dispatchers.IO) { fetchUpstreamGeckoVersion(channel) }
            val remoteDeferred = async(Dispatchers.IO) { UpdateChecker.fetchRemoteVersion() }
            upstreamDeferred.await() to remoteDeferred.await()
        }
        val hasApkUpdate = remoteApp != null && UpdateChecker.isUpdateAvailable(
            BuildConfig.VERSION_CODE,
            BuildConfig.VERSION_NAME,
            remoteApp
        )
        val hasUpstream = !upstreamGecko.isNullOrBlank() &&
            compareGeckoViewVersions(upstreamGecko, BuildConfig.GECKOVIEW_VERSION) > 0

        return EngineUpdateReport(
            bundledGeckoVersion = BuildConfig.GECKOVIEW_VERSION,
            bundledFirefoxVersion = BuildConfig.FIREFOX_VERSION,
            channel = channel,
            upstreamGeckoVersion = upstreamGecko,
            remoteAppInfo = remoteApp,
            hasAppApkUpdate = hasApkUpdate,
            hasUpstreamEngineUpdate = hasUpstream
        )
    }
}
