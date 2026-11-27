package com.dextop.browser

import android.app.Application
import com.dextop.browser.adblock.AdblockManager
import com.dextop.browser.data.BrowserRepository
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

    override fun onCreate() {
        super.onCreate()
        repository = BrowserRepository(this)
        adblockManager = AdblockManager(this)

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
            .globalPrivacyControlEnabled(true)
            .preferredColorScheme(GeckoRuntimeSettings.COLOR_SCHEME_SYSTEM)
            .webManifest(true)
            .automaticFontSizeAdjustment(false)
            .fontSizeFactor(1.0f)
            .consoleOutput(BuildConfig.DEBUG)
            .build()

        geckoRuntime = GeckoRuntime.create(this, runtimeSettings)
        adblockManager.installAndAttach(geckoRuntime)
    }
}
