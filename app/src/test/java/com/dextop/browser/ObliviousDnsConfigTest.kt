package com.dextop.browser

import com.dextop.browser.adblock.AdblockManager
import com.dextop.browser.adblock.AdblockStatus
import com.dextop.browser.adblock.GeckoPrefValue
import com.dextop.browser.adblock.ObliviousDnsPreset
import com.dextop.browser.adblock.SecureDnsMode
import com.dextop.browser.adblock.SecureDnsProvider
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class ObliviousDnsConfigTest {

    @Test
    fun buildObliviousDnsGeckoPrefs_setsOhttpPrefsWhenEnabledWithBuiltInPreset() {
        val status = AdblockStatus(
            secureDnsMode = SecureDnsMode.AUTOMATIC,
            obliviousHttpDnsEnabled = true,
            obliviousDnsPreset = ObliviousDnsPreset.FASTLY_CLOUDFLARE
        )

        assertTrue(status.isOhttpDnsActive)
        val specs = AdblockManager.buildObliviousDnsGeckoPrefs(status)
        val byName = specs.associate { it.name to it.value }

        assertEquals(GeckoPrefValue.Bool(false), byName["network.trr.useGET"])
        assertEquals(GeckoPrefValue.Str("https://dooh.waterfox.net/"), byName["network.trr.ohttp.relay_uri"])
        assertEquals(
            GeckoPrefValue.Str("https://dooh.cloudflare-dns.com/.well-known/doohconfig"),
            byName["network.trr.ohttp.config_uri"]
        )
        assertEquals(GeckoPrefValue.Str("https://dooh.cloudflare-dns.com/dns-query"), byName["network.trr.ohttp.uri"])
        assertEquals(GeckoPrefValue.Bool(true), byName["network.trr.use_ohttp"])
        // Ensure use_ohttp is applied after relay/config/target URIs
        assertEquals("network.trr.use_ohttp", specs.last().name)
    }

    @Test
    fun buildObliviousDnsGeckoPrefs_clearsOhttpPrefsWhenDisabledOrDnsOff() {
        val offDns = AdblockStatus(
            secureDnsMode = SecureDnsMode.OFF,
            obliviousHttpDnsEnabled = true,
            obliviousDnsPreset = ObliviousDnsPreset.FASTLY_CLOUDFLARE
        )
        assertFalse(offDns.isOhttpDnsActive)
        val offMap = AdblockManager.buildObliviousDnsGeckoPrefs(offDns).associate { it.name to it.value }
        assertEquals(GeckoPrefValue.Bool(false), offMap["network.trr.use_ohttp"])
        assertNull(offMap["network.trr.useGET"])
        assertNull(offMap["network.trr.ohttp.relay_uri"])
        assertNull(offMap["network.trr.ohttp.config_uri"])
        assertNull(offMap["network.trr.ohttp.uri"])

        val disabledOhttp = AdblockStatus(
            secureDnsMode = SecureDnsMode.STRICT,
            obliviousHttpDnsEnabled = false,
            obliviousDnsPreset = ObliviousDnsPreset.FASTLY_CLOUDFLARE
        )
        assertFalse(disabledOhttp.isOhttpDnsActive)
        val disabledMap = AdblockManager.buildObliviousDnsGeckoPrefs(disabledOhttp).associate { it.name to it.value }
        assertEquals(GeckoPrefValue.Bool(false), disabledMap["network.trr.use_ohttp"])
        assertNull(disabledMap["network.trr.ohttp.relay_uri"])
    }

    @Test
    fun customOhttpEndpoints_resolveFallbackUriAndValidateHttps() {
        val custom = AdblockStatus(
            secureDnsMode = SecureDnsMode.STRICT,
            secureDnsProvider = SecureDnsProvider.CUSTOM,
            customDohUri = "",
            obliviousHttpDnsEnabled = true,
            obliviousDnsPreset = ObliviousDnsPreset.CUSTOM,
            customOhttpRelayUri = "https://relay.example.org/",
            customOhttpConfigUri = "https://dns.example.org/.well-known/doohconfig",
            customOhttpTargetUri = "https://dns.example.org/dns-query"
        )
        assertTrue(custom.isOhttpDnsActive)
        assertEquals("https://dns.example.org/dns-query", custom.effectiveTrrFallbackUri)

        assertTrue(AdblockManager.isValidHttpsEndpoint("https://dooh.waterfox.net/"))
        assertFalse(AdblockManager.isValidHttpsEndpoint("http://dooh.waterfox.net/"))
        assertFalse(AdblockManager.isValidHttpsEndpoint("https://"))
        assertFalse(AdblockManager.isValidHttpsEndpoint(""))
    }
}
