package com.dextop.browser.adblock

import android.content.Context
import android.content.SharedPreferences
import com.dextop.browser.crash.CrashLogger
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.withTimeoutOrNull
import org.json.JSONArray
import org.json.JSONObject
import org.mozilla.geckoview.GeckoRuntime
import org.mozilla.geckoview.WebExtension
import java.util.UUID
import java.util.concurrent.ConcurrentHashMap

data class AdblockStatus(
    val globalEnabled: Boolean = true,
    val cosmeticEnabled: Boolean = true,
    val indonesianEnabled: Boolean = true,
    val sponsorBlockEnabled: Boolean = true,
    val blockYoutubeShortsEnabled: Boolean = false,
    val strictEtpEnabled: Boolean = true,
    val totalBlockedSession: Long = 0L,
    val allowlistedHosts: Set<String> = emptySet(),
    val customBlockedDomains: Set<String> = emptySet(),
    val blockedByPageHost: Map<String, PageBlockStats> = emptyMap()
)

data class PageBlockStats(
    val count: Int = 0,
    val recentDomains: List<String> = emptyList()
)

/**
 * Coordinates Dextop's default-on adblocker:
 * 1) Built-in GeckoView WebExtension (network + cosmetic blocking)
 * 2) GeckoView native ContentBlocking (Strict ETP + query stripping + Safe Browsing)
 */
class AdblockManager(context: Context) {

    companion object {
        const val EXTENSION_ID = "adblock@dextop.browser"
        const val EXTENSION_URI = "resource://android/assets/extensions/dextop_adblock/"
        const val NATIVE_APP_ID = "dextopAdblock"

        private const val PREFS_NAME = "dextop_adblock_prefs"
        private const val KEY_GLOBAL_ENABLED = "global_enabled"
        private const val KEY_COSMETIC_ENABLED = "cosmetic_enabled"
        private const val KEY_INDONESIAN_ENABLED = "indonesian_enabled"
        private const val KEY_SPONSORBLOCK_ENABLED = "sponsorblock_enabled"
        private const val KEY_BLOCK_YOUTUBE_SHORTS = "block_youtube_shorts"
        private const val KEY_STRICT_ETP = "strict_etp"
        private const val KEY_ALLOWLIST = "allowlisted_hosts"
        private const val KEY_CUSTOM_RULES = "custom_blocked_domains"
        private const val MAX_RECENT_DOMAINS = 25

        val DEFAULT_SPONSORBLOCK_CATEGORIES = listOf(
            "sponsor",
            "selfpromo",
            "interaction",
            "intro",
            "outro",
            "music_offtopic"
        )
    }

    private val appContext: Context = context.applicationContext

    private val prefs: SharedPreferences =
        appContext.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)

    private val _status = MutableStateFlow(loadInitialStatus())
    val status: StateFlow<AdblockStatus> = _status.asStateFlow()

    private val pageStatsMap = ConcurrentHashMap<String, PageBlockStats>()
    private val hostFaviconHints = ConcurrentHashMap<String, String>()
    private val pendingMcpEvals = ConcurrentHashMap<String, CompletableDeferred<JSONObject>>()
    private var faviconListener: ((String, String) -> Unit)? = null
    private var openTabListener: ((String, Boolean) -> Unit)? = null
    private var activePort: WebExtension.Port? = null

    fun setFaviconListener(listener: ((pageUrl: String, iconUrl: String) -> Unit)?) {
        faviconListener = listener
    }

    fun setOpenTabListener(listener: ((url: String, select: Boolean) -> Unit)?) {
        openTabListener = listener
    }

    fun executeScriptInTab(targetUrl: String?, code: String, timeoutMs: Long = 10_000L): JSONObject {
        val port = activePort ?: return JSONObject()
            .put("ok", false)
            .put("error", "WebExtension bridge not connected yet")
        val requestId = UUID.randomUUID().toString()
        val deferred = CompletableDeferred<JSONObject>()
        pendingMcpEvals[requestId] = deferred
        return try {
            val payload = JSONObject()
                .put("type", "mcpExec")
                .put("requestId", requestId)
                .put("targetUrl", targetUrl.orEmpty())
                .put("code", code)
            port.postMessage(payload)
            runBlocking {
                withTimeoutOrNull(timeoutMs) { deferred.await() }
                    ?: JSONObject().put("ok", false).put("error", "Script execution timed out")
            }
        } catch (err: Throwable) {
            JSONObject().put("ok", false).put("error", err.message ?: "Script execution failed")
        } finally {
            pendingMcpEvals.remove(requestId)
        }
    }

    fun getFaviconHint(pageUrl: String?): String? {
        val host = AdblockRuleMatcher.normalizeHost(pageUrl) ?: return null
        return hostFaviconHints[host]
    }

    private fun loadInitialStatus(): AdblockStatus {
        return AdblockStatus(
            globalEnabled = prefs.getBoolean(KEY_GLOBAL_ENABLED, true),
            cosmeticEnabled = prefs.getBoolean(KEY_COSMETIC_ENABLED, true),
            indonesianEnabled = prefs.getBoolean(KEY_INDONESIAN_ENABLED, true),
            sponsorBlockEnabled = prefs.getBoolean(KEY_SPONSORBLOCK_ENABLED, true),
            blockYoutubeShortsEnabled = prefs.getBoolean(KEY_BLOCK_YOUTUBE_SHORTS, false),
            strictEtpEnabled = prefs.getBoolean(KEY_STRICT_ETP, true),
            allowlistedHosts = prefs.getStringSet(KEY_ALLOWLIST, emptySet())?.toSet() ?: emptySet(),
            customBlockedDomains = prefs.getStringSet(KEY_CUSTOM_RULES, emptySet())?.toSet() ?: emptySet()
        )
    }

    fun installAndAttach(runtime: GeckoRuntime) {
        val controller = runtime.webExtensionController
        controller.ensureBuiltIn(EXTENSION_URI, EXTENSION_ID).accept(
            { ext ->
                if (ext == null) return@accept
                controller.setAllowedInPrivateBrowsing(ext, true)
                ext.setMessageDelegate(object : WebExtension.MessageDelegate {
                    override fun onConnect(port: WebExtension.Port) {
                        activePort = port
                        port.setDelegate(object : WebExtension.PortDelegate {
                            override fun onPortMessage(message: Any, port: WebExtension.Port) {
                                runCatching { handleExtensionMessage(message) }
                                    .onFailure { err ->
                                        CrashLogger.logNonFatal(appContext, "AdblockPortMessage", err)
                                    }
                            }

                            override fun onDisconnect(port: WebExtension.Port) {
                                if (activePort === port) {
                                    activePort = null
                                }
                            }
                        })
                        pushConfigToExtension()
                    }
                }, NATIVE_APP_ID)
            },
            { err ->
                CrashLogger.logNonFatal(
                    appContext,
                    "AdblockExtensionInstall",
                    err,
                    "Built-in AdShield extension failed to attach"
                )
            }
        )
    }

    private fun handleExtensionMessage(message: Any) {
        val json = message as? JSONObject ?: return
        when (json.optString("type")) {
            "blocked" -> {
                val pageHost = AdblockRuleMatcher.normalizeHost(json.optString("pageHost")) ?: "global"
                val blockedHost = json.optString("blockedHost").ifBlank { "tracker" }
                recordBlockedHit(pageHost, blockedHost)
            }
            "favicon" -> {
                val pageUrl = json.optString("pageUrl")
                val iconUrl = json.optString("iconUrl")
                if (pageUrl.isNotBlank() && iconUrl.isNotBlank()) {
                    AdblockRuleMatcher.normalizeHost(pageUrl)?.let { host ->
                        hostFaviconHints[host] = iconUrl
                    }
                    faviconListener?.invoke(pageUrl, iconUrl)
                }
            }
            "openInNewTab" -> {
                val url = json.optString("url")
                val active = json.optBoolean("active", false)
                if (url.isNotBlank()) {
                    openTabListener?.invoke(url, active)
                }
            }
            "mcpExecResult" -> {
                val requestId = json.optString("requestId")
                val deferred = pendingMcpEvals.remove(requestId) ?: return
                if (!json.optBoolean("ok", false)) {
                    deferred.complete(
                        JSONObject()
                            .put("ok", false)
                            .put("error", json.optString("error", "Script evaluation failed"))
                    )
                    return
                }
                val rawResult = json.optString("resultJson", "")
                val parsed = runCatching { JSONObject(rawResult) }.getOrElse {
                    JSONObject().put("ok", true).put("value", rawResult)
                }
                deferred.complete(parsed)
            }
        }
    }

    fun recordNativeBlock(pageUrl: String?, blockedUrl: String) {
        val pageHost = AdblockRuleMatcher.normalizeHost(pageUrl) ?: "global"
        val blockedHost = AdblockRuleMatcher.normalizeHost(blockedUrl) ?: blockedUrl
        recordBlockedHit(pageHost, blockedHost)
    }

    private fun recordBlockedHit(pageHost: String, blockedHost: String) {
        val current = pageStatsMap[pageHost] ?: PageBlockStats()
        val updatedDomains = buildList {
            add(blockedHost)
            current.recentDomains.forEach { if (it != blockedHost && size < MAX_RECENT_DOMAINS) add(it) }
        }
        pageStatsMap[pageHost] = PageBlockStats(
            count = current.count + 1,
            recentDomains = updatedDomains
        )
        val snap = _status.value
        _status.value = snap.copy(
            totalBlockedSession = snap.totalBlockedSession + 1,
            blockedByPageHost = pageStatsMap.toMap()
        )
    }

    fun clearPageStats(url: String?) {
        val host = AdblockRuleMatcher.normalizeHost(url) ?: return
        pageStatsMap.remove(host)
        _status.value = _status.value.copy(blockedByPageHost = pageStatsMap.toMap())
    }

    fun statsForUrl(url: String?): PageBlockStats {
        val host = AdblockRuleMatcher.normalizeHost(url) ?: return PageBlockStats()
        return _status.value.blockedByPageHost[host] ?: PageBlockStats()
    }

    fun isProtectedForUrl(url: String?): Boolean {
        val snap = _status.value
        return AdblockRuleMatcher.isSiteProtected(url, snap.globalEnabled, snap.allowlistedHosts)
    }

    fun setGlobalEnabled(enabled: Boolean) {
        prefs.edit().putBoolean(KEY_GLOBAL_ENABLED, enabled).apply()
        _status.value = _status.value.copy(globalEnabled = enabled)
        pushConfigToExtension()
    }

    fun setCosmeticEnabled(enabled: Boolean) {
        prefs.edit().putBoolean(KEY_COSMETIC_ENABLED, enabled).apply()
        _status.value = _status.value.copy(cosmeticEnabled = enabled)
        pushConfigToExtension()
    }

    fun setIndonesianEnabled(enabled: Boolean) {
        prefs.edit().putBoolean(KEY_INDONESIAN_ENABLED, enabled).apply()
        _status.value = _status.value.copy(indonesianEnabled = enabled)
        pushConfigToExtension()
    }

    fun setSponsorBlockEnabled(enabled: Boolean) {
        prefs.edit().putBoolean(KEY_SPONSORBLOCK_ENABLED, enabled).apply()
        _status.value = _status.value.copy(sponsorBlockEnabled = enabled)
        pushConfigToExtension()
    }

    fun setBlockYoutubeShortsEnabled(enabled: Boolean) {
        prefs.edit().putBoolean(KEY_BLOCK_YOUTUBE_SHORTS, enabled).apply()
        _status.value = _status.value.copy(blockYoutubeShortsEnabled = enabled)
        pushConfigToExtension()
    }

    fun setStrictEtpEnabled(enabled: Boolean) {
        prefs.edit().putBoolean(KEY_STRICT_ETP, enabled).apply()
        _status.value = _status.value.copy(strictEtpEnabled = enabled)
    }

    fun toggleSiteAllowlist(url: String?): Boolean {
        val host = AdblockRuleMatcher.normalizeHost(url) ?: return false
        val current = _status.value.allowlistedHosts.toMutableSet()
        val nowProtected = if (current.contains(host)) {
            current.remove(host)
            true
        } else {
            current.add(host)
            false
        }
        prefs.edit().putStringSet(KEY_ALLOWLIST, current).apply()
        _status.value = _status.value.copy(allowlistedHosts = current.toSet())
        pushConfigToExtension()
        return nowProtected
    }

    fun addCustomBlockedDomain(rawDomain: String): Boolean {
        val normalized = AdblockRuleMatcher.normalizeHost(rawDomain) ?: return false
        val current = _status.value.customBlockedDomains.toMutableSet()
        if (!current.add(normalized)) return false
        prefs.edit().putStringSet(KEY_CUSTOM_RULES, current).apply()
        _status.value = _status.value.copy(customBlockedDomains = current.toSet())
        pushConfigToExtension()
        return true
    }

    fun removeCustomBlockedDomain(domain: String) {
        val current = _status.value.customBlockedDomains.toMutableSet()
        if (current.remove(domain)) {
            prefs.edit().putStringSet(KEY_CUSTOM_RULES, current).apply()
            _status.value = _status.value.copy(customBlockedDomains = current.toSet())
            pushConfigToExtension()
        }
    }

    private fun pushConfigToExtension() {
        val port = activePort ?: return
        val snap = _status.value
        val payload = JSONObject().apply {
            put("type", "config")
            put("enabled", snap.globalEnabled)
            put("cosmeticEnabled", snap.cosmeticEnabled)
            put("indonesianEnabled", snap.indonesianEnabled)
            put("sponsorBlockEnabled", snap.sponsorBlockEnabled)
            put("blockYoutubeShorts", snap.blockYoutubeShortsEnabled)
            put("sponsorBlockCategories", JSONArray(DEFAULT_SPONSORBLOCK_CATEGORIES))
            put("allowlistedHosts", JSONArray(snap.allowlistedHosts.toList()))
            put("customBlockedDomains", JSONArray(snap.customBlockedDomains.toList()))
        }
        runCatching { port.postMessage(payload) }
    }
}
