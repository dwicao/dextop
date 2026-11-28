package com.dextop.browser

import com.dextop.browser.adblock.AdblockRuleMatcher
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class AdblockRuleMatcherTest {

    @Test
    fun normalizeHost_extractsLowercaseHostFromUrlsAndRawDomains() {
        assertEquals("ads.example.com", AdblockRuleMatcher.normalizeHost("https://Ads.Example.com/banner.js?x=1"))
        assertEquals("doubleclick.net", AdblockRuleMatcher.normalizeHost("  doubleclick.net:443/pixel "))
        assertNull(AdblockRuleMatcher.normalizeHost("not a host"))
        assertNull(AdblockRuleMatcher.normalizeHost("localhost"))
        assertNull(AdblockRuleMatcher.normalizeHost(""))
    }

    @Test
    fun matchesDomainSet_matchesExactAndSubdomainsOnly() {
        val rules = setOf("doubleclick.net", "taboola.com")
        assertTrue(AdblockRuleMatcher.matchesDomainSet("doubleclick.net", rules))
        assertTrue(AdblockRuleMatcher.matchesDomainSet("securepubads.g.doubleclick.net", rules))
        assertTrue(AdblockRuleMatcher.matchesDomainSet("cdn.taboola.com", rules))
        assertFalse(AdblockRuleMatcher.matchesDomainSet("notdoubleclick.net", rules))
        assertFalse(AdblockRuleMatcher.matchesDomainSet("example.org", rules))
    }

    @Test
    fun isSiteProtected_respectsGlobalToggleAndAllowlist() {
        val allowlist = setOf("example.com")
        assertTrue(AdblockRuleMatcher.isSiteProtected("https://news.ycombinator.com", true, allowlist))
        assertFalse(AdblockRuleMatcher.isSiteProtected("https://sub.example.com/article", true, allowlist))
        assertFalse(AdblockRuleMatcher.isSiteProtected("https://news.ycombinator.com", false, allowlist))
    }

    @Test
    fun isIndonesianBlockedUrl_detectsIndonesianAdNetworksAndPatterns() {
        assertTrue(AdblockRuleMatcher.isIndonesianBlockedUrl("https://adserver.detik.com/banner.js"))
        assertTrue(AdblockRuleMatcher.isIndonesianBlockedUrl("https://jsc.mgid.com/widget/123.js"))
        assertTrue(AdblockRuleMatcher.isIndonesianBlockedUrl("https://cdn.example.co.id/assets/banner-iklan/promo.png"))
        assertFalse(AdblockRuleMatcher.isIndonesianBlockedUrl("https://www.kompas.com/tren/read/2026/01/01/berita"))
    }

    @Test
    fun youtubeShortsHelpers_detectShortsFeedsAndVideoIds() {
        assertTrue(AdblockRuleMatcher.isYoutubeHost("https://www.youtube.com/shorts/abc123DEF45"))
        assertTrue(AdblockRuleMatcher.isYoutubeHost("m.youtube.com"))
        assertFalse(AdblockRuleMatcher.isYoutubeHost("notyoutube.com"))

        assertEquals(
            "abc123DEF45",
            AdblockRuleMatcher.extractYoutubeShortsVideoId("https://www.youtube.com/shorts/abc123DEF45?feature=share")
        )
        assertNull(AdblockRuleMatcher.extractYoutubeShortsVideoId("https://www.youtube.com/watch?v=abc123DEF45"))

        assertTrue(AdblockRuleMatcher.isYoutubeShortsFeedUrl("https://m.youtube.com/shorts"))
        assertTrue(AdblockRuleMatcher.isYoutubeShortsFeedUrl("https://www.youtube.com/shorts/"))
        assertFalse(AdblockRuleMatcher.isYoutubeShortsFeedUrl("https://www.youtube.com/feed/subscriptions"))
    }
}
