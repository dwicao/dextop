package com.dextop.browser

import android.app.Application
import com.dextop.browser.adblock.AdblockManager
import com.dextop.browser.crash.CrashLogger
import com.dextop.browser.data.BrowserRepository
import com.dextop.browser.data.MultiConnectionDownloader
import com.dextop.browser.extensions.ExtensionManager
import com.dextop.browser.mcp.DextopMcpBridge
import com.dextop.browser.mcp.DextopMcpServer
import com.dextop.browser.mcp.DextopMcpService
import org.mozilla.geckoview.ContentBlocking
import org.mozilla.geckoview.GeckoRuntime
import org.mozilla.geckoview.GeckoRuntimeSettings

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

    override fun onCreate() {
        super.onCreate()
        CrashLogger.install(this)

        // GeckoView launches :tab, :isolatedTab, :gpu, :media, and :crashhelper services in separate processes.
        // Only the main browser process must initialize GeckoRuntime, repositories, and preferences.
        if (!CrashLogger.isMainProcess(this)) {
            return
        }

        repository = BrowserRepository(this)
        downloader = MultiConnectionDownloader(this, repository)
        adblockManager = AdblockManager(this)
        extensionManager = ExtensionManager(this)

        val strictEtp = adblockManager.status.value.strictEtpEnabled
        val contentBlockingSettings = ContentBlocking.Settings.Builder()
            .antiTracking(
                if (strictEtp) ContentBlocking.AntiTracking.STRICT
                else ContentBlocking.AntiTracking.DEFAULT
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

        val runtimeSettings = GeckoRuntimeSettings.Builder()
            .contentBlocking(contentBlockingSettings)
            .extensionsProcessEnabled(true)
            .extensionsWebAPIEnabled(true)
            .globalPrivacyControlEnabled(true)
            .preferredColorScheme(GeckoRuntimeSettings.COLOR_SCHEME_SYSTEM)
            .webManifest(true)
            .automaticFontSizeAdjustment(false)
            .fontSizeFactor(1.0f)
            .consoleOutput(BuildConfig.DEBUG)
            .build()

        geckoRuntime = GeckoRuntime.create(this, runtimeSettings)
        geckoRuntime.delegate = GeckoRuntime.Delegate {
            CrashLogger.logNonFatal(
                this,
                "GeckoRuntime.onShutdown",
                null,
                "GeckoRuntime shut down unexpectedly"
            )
        }
        adblockManager.installAndAttach(geckoRuntime)
        extensionManager.attach(geckoRuntime)

        mcpBridge = DextopMcpBridge(this)
        mcpServer = DextopMcpServer(this) { toolName, args ->
            mcpBridge.executeTool(toolName, args)
        }
        mcpServer.startIfEnabled()
        DextopMcpService.syncServiceState(this, mcpServer.state.value)
    }
}
