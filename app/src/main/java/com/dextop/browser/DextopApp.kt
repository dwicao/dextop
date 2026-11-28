package com.dextop.browser

import android.app.Application
import android.os.Bundle
import android.system.Os
import com.dextop.browser.adblock.AdblockManager
import com.dextop.browser.adblock.ColorSchemeOverride
import com.dextop.browser.adblock.FingerprintProfileEngine
import com.dextop.browser.adblock.FingerprintingMode
import com.dextop.browser.adblock.ScreenProfilePreset
import com.dextop.browser.agent.GeminiMcpBridge
import com.dextop.browser.agent.McpCallResponse
import com.dextop.browser.agent.McpProtocol
import com.dextop.browser.crash.CrashLogger
import com.dextop.browser.data.BrowserRepository
import com.dextop.browser.data.MultiConnectionDownloader
import com.dextop.browser.dex.DexEnvironment
import com.dextop.browser.extensions.ExtensionManager
import com.dextop.browser.mcp.DextopMcpBridge
import com.dextop.browser.mcp.DextopMcpServer
import com.dextop.browser.mcp.DextopMcpService
import com.dextop.browser.tabs.TabManager
import org.mozilla.geckoview.ContentBlocking
import org.mozilla.geckoview.GeckoRuntime
import org.mozilla.geckoview.GeckoRuntimeSettings
import java.util.TimeZone

class DextopApp : Application() {

    lateinit var geckoRuntime: GeckoRuntime
        private set

    lateinit var adblockManager: AdblockManager
        private set

    lateinit var repository: BrowserRepository
        private set

    lateinit var downloader: MultiConnectionDownloader
        private set

    lateinit var extensionManager: ExtensionManager
        private set

    lateinit var mcpBridge: DextopMcpBridge
        private set

    lateinit var mcpServer: DextopMcpServer
        private set

    lateinit var geminiMcpBridge: GeminiMcpBridge
        private set

    override fun onCreate() {
        super.onCreate()
        CrashLogger.install(this)

        // Apply profile timezone before child (:tab / :isolatedTab) processes or Gecko ICU initialize.
        val startupEnv = AdblockManager.readStartupEnv(this)
        if (startupEnv.timezoneOverride.isNotBlank()) {
            runCatching {
                Os.setenv("TZ", startupEnv.timezoneOverride, true)
                TimeZone.setDefault(TimeZone.getTimeZone(startupEnv.timezoneOverride))
            }
        }

        // GeckoView launches :tab, :isolatedTab, :gpu, :media, and :crashhelper services in separate processes.
        // Only the main browser process must initialize GeckoRuntime, repositories, and preferences.
        if (!CrashLogger.isMainProcess(this)) {
            return
        }

        repository = BrowserRepository(this)
        downloader = MultiConnectionDownloader(this, repository)
        adblockManager = AdblockManager(this)
        extensionManager = ExtensionManager(this)

        val status = adblockManager.status.value
        val strictEtp = status.strictEtpEnabled
        val fpFlag = if (status.fingerprintingMode != com.dextop.browser.adblock.FingerprintingMode.OFF) {
            ContentBlocking.AntiTracking.FINGERPRINTING
        } else {
            0
        }
        val contentBlockingSettings = ContentBlocking.Settings.Builder()
            .antiTracking(
                (if (strictEtp) ContentBlocking.AntiTracking.STRICT else ContentBlocking.AntiTracking.DEFAULT) or fpFlag
            )
            .safeBrowsing(ContentBlocking.SafeBrowsing.DEFAULT)
            .cookieBehavior(ContentBlocking.CookieBehavior.ACCEPT_FIRST_PARTY_AND_ISOLATE_OTHERS)
            .cookieBehaviorPrivateMode(ContentBlocking.CookieBehavior.ACCEPT_FIRST_PARTY_AND_ISOLATE_OTHERS)
            .enhancedTrackingProtectionLevel(
                if (strictEtp) ContentBlocking.EtpLevel.STRICT
                else ContentBlocking.EtpLevel.DEFAULT
            )
            .enhancedTrackingProtectionCategory(
                if (strictEtp) ContentBlocking.EtpCategory.STRICT
                else ContentBlocking.EtpCategory.STANDARD
            )
            .strictSocialTrackingProtection(true)
            .cookiePurging(true)
            .queryParameterStrippingEnabled(true)
            .queryParameterStrippingPrivateBrowsingEnabled(true)
            .emailTrackerBlockingPrivateMode(true)
            .build()

        val initialDexState = DexEnvironment.inspect(
            context = this,
            config = resources.configuration,
            preference = repository.desktopModePreference
        )
        val initialShieldConfig = status.toShieldConfig(initialDexState.effectiveDesktopUserAgent)
        val effectiveTz = status.timezoneOverride.ifBlank { startupEnv.timezoneOverride }
        val effectiveLocale = FingerprintProfileEngine.resolveEffectiveLocaleTag(initialShieldConfig)
        val colorScheme = when (status.colorSchemeOverride) {
            ColorSchemeOverride.DARK -> GeckoRuntimeSettings.COLOR_SCHEME_DARK
            ColorSchemeOverride.LIGHT -> GeckoRuntimeSettings.COLOR_SCHEME_LIGHT
            ColorSchemeOverride.SYSTEM -> GeckoRuntimeSettings.COLOR_SCHEME_SYSTEM
        }

        val runtimeSettings = GeckoRuntimeSettings.Builder()
            .contentBlocking(contentBlockingSettings)
            .extensionsProcessEnabled(true)
            .extensionsWebAPIEnabled(true)
            .globalPrivacyControlEnabled(true)
            .useMaxScreenDepth(false)
            .trustedRecursiveResolverMode(status.secureDnsMode.trrMode)
            .apply {
                if (status.activeDohUri.isNotBlank()) {
                    defaultRecursiveResolverUri(status.activeDohUri)
                    trustedRecursiveResolverUri(status.activeDohUri)
                }
                if (effectiveTz.isNotBlank()) {
                    extras(Bundle().apply {
                        putString("env0", "TZ=$effectiveTz")
                    })
                }
                if (status.localeOverride.isNotBlank() ||
                    status.fingerprintingMode == FingerprintingMode.STRICT ||
                    status.preventLanguageFingerprinting
                ) {
                    locales(arrayOf(effectiveLocale))
                }
                if (status.screenPreset != ScreenProfilePreset.DEVICE_DEX &&
                    status.screenPreset.width > 0 &&
                    status.screenPreset.height > 0
                ) {
                    screenSizeOverride(status.screenPreset.width, status.screenPreset.height)
                    if (status.screenPreset.dpr > 0f) {
                        displayDensityOverride(status.screenPreset.dpr)
                    }
                }
            }
            .preferredColorScheme(colorScheme)
            .webManifest(true)
            .automaticFontSizeAdjustment(false)
            .fontSizeFactor(1.0f)
            .consoleOutput(BuildConfig.DEBUG)
            .build()

        geckoRuntime = GeckoRuntime.create(this, runtimeSettings)
        downloader.attachRuntime(geckoRuntime)
        geckoRuntime.delegate = GeckoRuntime.Delegate {
            CrashLogger.logNonFatal(
                this,
                "GeckoRuntime.onShutdown",
                null,
                "GeckoRuntime shut down unexpectedly"
            )
        }
        adblockManager.installAndAttach(geckoRuntime)
        adblockManager.syncNativeFingerprintPrefs(initialDexState.effectiveDesktopUserAgent)
        TabManager.syncNativeIdentityPrefs(
            desktopMode = initialDexState.effectiveDesktopUserAgent,
            stealthModeEnabled = status.stealthModeEnabled,
            identityPreset = status.identityPreset
        )
        extensionManager.attach(geckoRuntime)

        mcpBridge = DextopMcpBridge(this)
        mcpServer = DextopMcpServer(this) { toolName, args ->
            mcpBridge.executeTool(toolName, args)
        }
        geminiMcpBridge = GeminiMcpBridge(this).apply {
            localBrowserToolsProvider = {
                McpProtocol.parseToolsList(
                    org.json.JSONObject().put(
                        "result",
                        org.json.JSONObject().put("tools", DextopMcpServer.toolDefinitions())
                    )
                ).filter { it.name.startsWith("browser_") }
            }
            localBrowserToolFallback = { name, args ->
                val res = mcpBridge.executeTool(name, args)
                val text = buildString {
                    for (i in 0 until res.content.length()) {
                        val t = res.content.optJSONObject(i)?.optString("text", "").orEmpty()
                        if (t.isNotEmpty()) {
                            if (isNotEmpty()) append('\n')
                            append(t)
                        }
                    }
                }.ifBlank { "{}" }
                McpCallResponse(ok = !res.isError, output = text)
            }
        }
        adblockManager.geminiMcpHandler = { req ->
            geminiMcpBridge.handleExtensionAction(req)
        }
        mcpServer.startIfEnabled()
        DextopMcpService.syncServiceState(this, mcpServer.state.value)
    }
}
