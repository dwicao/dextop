package com.dextop.browser

import com.dextop.browser.adblock.ColorSchemeOverride
import com.dextop.browser.adblock.FingerprintProfileEngine
import com.dextop.browser.adblock.FingerprintShieldConfig
import com.dextop.browser.adblock.FingerprintingMode
import com.dextop.browser.adblock.GeckoPrefValue
import com.dextop.browser.adblock.IdentityProfilePreset
import com.dextop.browser.adblock.ScreenProfilePreset
import com.dextop.browser.adblock.WebRtcPolicy
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class FingerprintProfileConfigTest {

    @Test
    fun resolveDesktopIdentity_maintainsCrossApiCoherencePerPreset() {
        val win = FingerprintProfileEngine.resolveDesktopIdentity(
            desktopMode = true,
            stealthModeEnabled = true,
            requestedPreset = IdentityProfilePreset.DESKTOP_WINDOWS_11,
            firefoxVersion = "161.0",
            primaryAbi = "arm64-v8a"
        )!!
        assertEquals("Win32", win.platform)
        assertEquals("5.0 (Windows)", win.appVersion)
        assertEquals("Windows NT 10.0; Win64; x64", win.oscpu)
        assertTrue(win.userAgent.contains("Windows NT 10.0; Win64; x64; rv:161.0"))
        assertTrue(win.webglVendor!!.contains("NVIDIA"))
        assertTrue(win.webglRenderer!!.contains("Direct3D11"))
        assertEquals(0, win.maxTouchPoints)

        val mac = FingerprintProfileEngine.resolveDesktopIdentity(
            desktopMode = true,
            stealthModeEnabled = true,
            requestedPreset = IdentityProfilePreset.DESKTOP_MACOS,
            firefoxVersion = "161.0",
            primaryAbi = "arm64-v8a"
        )!!
        assertEquals("MacIntel", mac.platform)
        assertEquals("5.0 (Macintosh)", mac.appVersion)
        assertEquals("Intel Mac OS X 10.15", mac.oscpu)
        assertEquals("Apple", mac.webglVendor)

        val linux = FingerprintProfileEngine.resolveDesktopIdentity(
            desktopMode = true,
            stealthModeEnabled = true,
            requestedPreset = IdentityProfilePreset.NATIVE_STEALTH_LINUX,
            firefoxVersion = "161.0",
            primaryAbi = "arm64-v8a"
        )!!
        // NATIVE_STEALTH_LINUX enforces a coherent x86_64 Linux + Mesa Intel C++ identity
        // across both window and Dedicated WebWorkers (avoiding GeckoView USER_AGENT_MODE_DESKTOP leaks).
        assertEquals("Linux x86_64", linux.platform)
        assertEquals("5.0 (X11)", linux.appVersion)
        assertEquals("Linux x86_64", linux.oscpu)
        assertEquals("Intel", linux.webglVendor)

        val linuxX64 = FingerprintProfileEngine.resolveDesktopIdentity(
            desktopMode = true,
            stealthModeEnabled = true,
            requestedPreset = IdentityProfilePreset.DESKTOP_LINUX_X64,
            firefoxVersion = "161.0",
            primaryAbi = "arm64-v8a"
        )!!
        assertEquals("Linux x86_64", linuxX64.platform)
        assertEquals("5.0 (X11)", linuxX64.appVersion)
        assertEquals("Intel", linuxX64.webglVendor)

        assertNull(
            FingerprintProfileEngine.resolveDesktopIdentity(
                desktopMode = true,
                stealthModeEnabled = true,
                requestedPreset = IdentityProfilePreset.DESKTOP_WINDOWS_11,
                firefoxVersion = "161.0",
                primaryAbi = "arm64-v8a",
                fingerprintingMode = FingerprintingMode.OFF
            )
        )
    }

    @Test
    fun buildNativeGeckoPrefs_alignsAll13VectorsWithoutContradictions() {
        val cfg = FingerprintShieldConfig(
            desktopMode = true,
            stealthModeEnabled = true,
            fingerprintingMode = FingerprintingMode.STANDARD,
            identityPreset = IdentityProfilePreset.DESKTOP_WINDOWS_11,
            screenPreset = ScreenProfilePreset.FHD_1080P,
            colorSchemeOverride = ColorSchemeOverride.DARK,
            webRtcPolicy = WebRtcPolicy.DISABLE_NON_PROXIED_UDP,
            localeOverride = "en-US",
            spoofWebGlEnabled = true,
            spoofDeviceSpecsEnabled = true,
            blockSensorsAndBattery = true
        )
        val prefs = FingerprintProfileEngine.buildNativeGeckoPrefs(
            config = cfg,
            firefoxVersion = "161.0",
            primaryAbi = "arm64-v8a",
            systemLocaleTag = "id-ID"
        ).associate { it.name to it.value }

        assertEquals(GeckoPrefValue.Str("Win32"), prefs["general.platform.override"])
        assertEquals(GeckoPrefValue.Str("5.0 (Windows)"), prefs["general.appversion.override"])
        assertEquals(GeckoPrefValue.Str("20181001000000"), prefs["general.buildID.override"])
        assertEquals(GeckoPrefValue.Str("Google Inc. (NVIDIA)"), prefs["webgl.override-unmasked-vendor"])
        assertEquals(GeckoPrefValue.Bool(false), prefs["dom.netinfo.enabled"])
        assertEquals(GeckoPrefValue.Bool(false), prefs["dom.battery.enabled"])
        assertEquals(GeckoPrefValue.Bool(false), prefs["device.sensors.enabled"])
        assertEquals(GeckoPrefValue.IntVal(8), prefs["dom.maxHardwareConcurrency"])
        assertEquals(
            GeckoPrefValue.IntVal(FingerprintProfileEngine.DEFAULT_STORAGE_QUOTA_KB),
            prefs["dom.quotaManager.temporaryStorage.fixedLimit"]
        )
        assertEquals(GeckoPrefValue.Bool(true), prefs["media.peerconnection.ice.proxy_only"])
        assertEquals(GeckoPrefValue.IntVal(0), prefs["layout.css.prefers-color-scheme.content-override"])
        assertEquals(GeckoPrefValue.Str("1.0"), prefs["layout.css.devPixelsPerPx"])
        assertEquals(GeckoPrefValue.Str("en-US, en"), prefs["intl.accept_languages"])
        assertEquals(GeckoPrefValue.Str("en-US"), prefs["intl.locale.requested"])
        assertEquals(GeckoPrefValue.IntVal(2), prefs["network.http.referer.XOriginTrimmingPolicy"])
        assertNull(prefs["dom.gamepad.enabled"])
    }

    @Test
    fun buildNativeGeckoPrefs_keepsNativeStealthZeroTamperAndOffClean() {
        val stealthStandard = FingerprintShieldConfig(
            desktopMode = true,
            stealthModeEnabled = true,
            fingerprintingMode = FingerprintingMode.STANDARD,
            identityPreset = IdentityProfilePreset.NATIVE_STEALTH_LINUX
        )
        val stealthPrefs = FingerprintProfileEngine.buildNativeGeckoPrefs(
            config = stealthStandard,
            firefoxVersion = "161.0",
            primaryAbi = "arm64-v8a",
            systemLocaleTag = "en-US"
        ).associate { it.name to it.value }

        assertEquals(GeckoPrefValue.Str("Linux x86_64"), stealthPrefs["general.platform.override"])
        assertEquals(GeckoPrefValue.Str("Linux x86_64"), stealthPrefs["general.oscpu.override"])
        assertEquals(GeckoPrefValue.Str("Intel"), stealthPrefs["webgl.override-unmasked-vendor"])
        assertEquals(GeckoPrefValue.IntVal(8), stealthPrefs["dom.maxHardwareConcurrency"])
        assertEquals(
            GeckoPrefValue.IntVal(FingerprintProfileEngine.DEFAULT_STORAGE_QUOTA_KB),
            stealthPrefs["dom.quotaManager.temporaryStorage.fixedLimit"]
        )
        assertNull(stealthPrefs["dom.gamepad.enabled"])

        val fpOff = FingerprintShieldConfig(
            desktopMode = true,
            stealthModeEnabled = true,
            fingerprintingMode = FingerprintingMode.OFF,
            identityPreset = IdentityProfilePreset.DESKTOP_WINDOWS_11
        )
        val offPrefs = FingerprintProfileEngine.buildNativeGeckoPrefs(
            config = fpOff,
            firefoxVersion = "161.0",
            primaryAbi = "arm64-v8a",
            systemLocaleTag = "en-US"
        ).associate { it.name to it.value }

        assertNull(offPrefs["general.useragent.override"])
        assertNull(offPrefs["general.appversion.override"])
        assertNull(offPrefs["general.platform.override"])
        assertNull(offPrefs["general.oscpu.override"])
        assertNull(offPrefs["general.buildID.override"])
        assertNull(offPrefs["general.useragent.compatMode.firefox"])
        assertNull(offPrefs["dom.maxHardwareConcurrency"])
        assertNull(offPrefs["dom.quotaManager.temporaryStorage.fixedLimit"])
        assertNull(offPrefs["dom.netinfo.enabled"])
        assertNull(offPrefs["dom.battery.enabled"])
        assertNull(offPrefs["device.sensors.enabled"])
        assertNull(offPrefs["dom.gamepad.enabled"])
        assertNull(offPrefs["media.peerconnection.enabled"])
        assertNull(offPrefs["media.peerconnection.ice.default_address_only"])
        assertNull(offPrefs["intl.accept_languages"])
        assertNull(offPrefs["browser.send_pings"])
        assertNull(offPrefs["network.http.referer.XOriginTrimmingPolicy"])
        assertNull(offPrefs["dom.security.https_only_mode_pbm"])
    }

    @Test
    fun buildRfpOverrides_matchesProtectionTiers() {
        assertEquals("", FingerprintProfileEngine.buildRfpOverrides(FingerprintingMode.OFF))
        assertEquals("", FingerprintProfileEngine.buildRfpOverrides(FingerprintingMode.STANDARD))

        val hardened = FingerprintProfileEngine.buildRfpOverrides(FingerprintingMode.NATIVE_HARDENED)
        assertTrue(hardened.contains("+CanvasRandomization"))
        assertTrue(hardened.contains("+EfficientCanvasRandomization"))
        assertTrue(hardened.contains("+AudioContext"))
        assertTrue(hardened.contains("+WebGPULimits"))
        assertTrue(hardened.contains("+DiskStorageLimit"))
        assertTrue(hardened.contains("+MediaDevices"))
        assertTrue(hardened.contains("-CSSPrefersColorScheme"))
        assertTrue(hardened.contains("-JSDateTimeUTC"))

        val strict = FingerprintProfileEngine.buildRfpOverrides(FingerprintingMode.STRICT)
        assertEquals("+AllTargets,-CSSPrefersColorScheme", strict)
    }

    @Test
    fun seedAndRegionHelpers_validateAndNormalizeInputs() {
        val s1 = FingerprintProfileEngine.generateProfileSeed()
        val s2 = FingerprintProfileEngine.generateProfileSeed()
        assertEquals(32, s1.length)
        assertTrue(FingerprintProfileEngine.isValidSeed(s1))
        assertNotEquals(s1, s2)
        assertFalse(FingerprintProfileEngine.isValidSeed("bad-seed"))

        assertEquals("America/New_York", FingerprintProfileEngine.normalizeTimezoneId("america/new_york"))
        assertEquals("", FingerprintProfileEngine.normalizeTimezoneId("Invalid/Zone"))

        assertEquals("en-US", FingerprintProfileEngine.normalizeLocaleTag("en_us"))
        assertEquals("id-ID", FingerprintProfileEngine.normalizeLocaleTag("id-id"))
        assertEquals("", FingerprintProfileEngine.normalizeLocaleTag("12345"))
    }
}
