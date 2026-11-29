package com.dextop.browser

import com.dextop.browser.adblock.AdblockManager
import com.dextop.browser.adblock.AdblockStatus
import com.dextop.browser.adblock.GeckoPrefValue
import com.dextop.browser.adblock.ObliviousDnsPreset
import com.dextop.browser.adblock.ObliviousHttpRelayBridge
import com.dextop.browser.adblock.SecureDnsMode
import com.dextop.browser.adblock.SecureDnsProvider
import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.net.HttpURLConnection
import java.net.URL

class ObliviousDnsConfigTest {

    @Test
    fun buildObliviousDnsGeckoPrefs_setsOhttpPrefsWhenEnabledWithBuiltInPreset() {
        val status = AdblockStatus(
            secureDnsMode = SecureDnsMode.AUTOMATIC,
            obliviousHttpDnsEnabled = true,
            obliviousDnsPreset = ObliviousDnsPreset.FASTLY_CLOUDFLARE
        )

        assertTrue(status.isOhttpDnsActive)
        val specs = AdblockManager.buildObliviousDnsGeckoPrefs(
            status,
            relayUriOverride = "http://127.0.0.1:41234/"
        )
        val byName = specs.associate { it.name to it.value }

        assertEquals(GeckoPrefValue.Bool(false), byName["network.trr.useGET"])
        assertEquals(GeckoPrefValue.Str("http://127.0.0.1:41234/"), byName["network.trr.ohttp.relay_uri"])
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

    @Test
    fun obliviousHttpRelayBridge_forwardsEncryptedOhttpWithAndroidFirefoxUserAgent() {
        val expectedReq = byteArrayOf(0x32, 0x00, 0x20, 0x01, 0x02, 0x03)
        val expectedResp = byteArrayOf(0x11, 0x22, 0x33, 0x44)
        var capturedUpstream = ""
        var capturedUa = ""
        var capturedCt = ""
        var capturedBody = ByteArray(0)

        val bridge = ObliviousHttpRelayBridge(
            firefoxVersion = "161.0",
            androidVersion = "16",
            upstreamConnector = { upstreamUrl, _, contentType, _, userAgent, body ->
                capturedUpstream = upstreamUrl
                capturedCt = contentType
                capturedUa = userAgent
                capturedBody = body
                ObliviousHttpRelayBridge.UpstreamResponse(
                    statusCode = 200,
                    statusMessage = "OK",
                    contentType = "message/ohttp-res",
                    body = expectedResp
                )
            }
        )

        try {
            val localUrl = bridge.ensureStarted("https://dooh.waterfox.net/")
            assertTrue(localUrl.startsWith("http://127.0.0.1:"))

            val conn = (URL(localUrl).openConnection() as HttpURLConnection).apply {
                requestMethod = "POST"
                doOutput = true
                setRequestProperty("Content-Type", "message/ohttp-req")
                setRequestProperty("Accept", "message/ohttp-res")
                // Simulate Gecko's TRRServiceChannel sending a Desktop Linux UA
                setRequestProperty("User-Agent", "Mozilla/5.0 (X11; Linux x86_64; rv:161.0) Gecko/20100101 Firefox/161.0")
            }
            conn.outputStream.use { it.write(expectedReq) }

            assertEquals(200, conn.responseCode)
            assertEquals("message/ohttp-res", conn.contentType)
            val actualResp = conn.inputStream.use { it.readBytes() }
            assertArrayEquals(expectedResp, actualResp)
            assertEquals("https://dooh.waterfox.net/", capturedUpstream)
            assertEquals("message/ohttp-req", capturedCt)
            assertEquals("Mozilla/5.0 (Android 16; Mobile; rv:161.0) Gecko/161.0 Firefox/161.0", capturedUa)
            assertArrayEquals(expectedReq, capturedBody)
            conn.disconnect()
        } finally {
            bridge.stop()
            assertEquals("", bridge.localRelayUri)
        }
    }
}
