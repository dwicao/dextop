package com.dextop.browser.adblock

import java.net.URI
import java.util.Locale

/**
 * Pure domain/host normalization and rule-matching helpers for Dextop AdShield.
 */
object AdblockRuleMatcher {

    fun normalizeHost(rawInput: String?): String? {
        if (rawInput.isNullOrBlank()) return null
        val trimmed = rawInput.trim().lowercase(Locale.ROOT)
        val candidate = if (trimmed.contains("://")) {
            runCatching { URI(trimmed).host }.getOrNull()
                ?: extractHostFallback(trimmed)
        } else {
            trimmed.substringAfter('@').substringBefore('/').substringBefore(':').substringBefore('?')
        }
        val clean = candidate.trimStart('.').trimEnd('.')
        if (clean.isEmpty() || clean.contains(' ') || !clean.contains('.')) {
            return null
        }
        return clean
    }

    private fun extractHostFallback(url: String): String {
        val afterScheme = url.substringAfter("://", url)
        val authority = afterScheme.substringBefore('/').substringBefore('?').substringBefore('#')
        return authority.substringAfter('@').substringBefore(':')
    }

    fun matchesDomainSet(host: String?, domainSet: Set<String>): Boolean {
        if (host.isNullOrBlank() || domainSet.isEmpty()) return false
        var candidate = host.lowercase(Locale.ROOT).trimEnd('.')
        while (candidate.isNotEmpty()) {
            if (domainSet.contains(candidate)) return true
            val dotIdx = candidate.indexOf('.')
            if (dotIdx == -1) break
            candidate = candidate.substring(dotIdx + 1)
        }
        return false
    }

    fun isSiteProtected(
        url: String?,
        globalEnabled: Boolean,
        allowlistedHosts: Set<String>
    ): Boolean {
        if (!globalEnabled) return false
        val host = normalizeHost(url) ?: return true
        return !matchesDomainSet(host, allowlistedHosts)
    }

    val INDONESIAN_AD_DOMAINS = setOf(
        "adserver.detik.com",
        "adx.detik.com",
        "ads.kompas.com",
        "ad.kompas.com",
        "ads.liputan6.com",
        "ads.kapanlagi.com",
        "ads.tribunnews.com",
        "ads.okezone.com",
        "ads.sindonews.com",
        "ads.suara.com",
        "ads.tempo.co",
        "ads.merdeka.com",
        "ads.viva.co.id",
        "ads.idntimes.com",
        "ads.kumparan.com",
        "ads.cnnindonesia.com",
        "ads.cnbcindonesia.com",
        "ads.vidio.com",
        "adx.kly.id",
        "idblognetwork.com",
        "adplus.co.id",
        "innity.com",
        "innity.net",
        "adskom.com",
        "genieessp.com",
        "mgid.com",
        "mgid.io",
        "dable.io",
        "accesstrade.co.id",
        "histats.com",
        "whos.amung.us",
        "adsterra.com",
        "propellerads.com",
        "popads.net",
        "popcash.net",
        "ads.desustream.com",
        "gaslah.my.id"
    )

    private val INDONESIAN_URL_PATTERNS = listOf(
        Regex("""(\/|_|-)(iklan|banner[-_]?iklan|slot[-_]?gacor|judi[-_]?online|sticky[-_]?ads|floating[-_]?ads)(\/|\.|_|-)""", RegexOption.IGNORE_CASE),
        Regex("""^https?:\/\/[^/]+\.(detik|kompas|tribunnews|liputan6|okezone|sindonews)\.(com|co\.id)\/.*(\/ads\/|\/iklan\/|adserver)""", RegexOption.IGNORE_CASE),
        Regex("""^https?://[^/]+/ads/(?:pp|pu)/""", RegexOption.IGNORE_CASE),
        Regex("""/p/pp_[0-9a-f]{16,}\.js""", RegexOption.IGNORE_CASE)
    )

    fun isIndonesianBlockedUrl(rawUrl: String?): Boolean {
        val host = normalizeHost(rawUrl)
        if (host != null && matchesDomainSet(host, INDONESIAN_AD_DOMAINS)) {
            return true
        }
        val url = rawUrl ?: return false
        return INDONESIAN_URL_PATTERNS.any { it.containsMatchIn(url) }
    }

    fun isYoutubeHost(host: String?): Boolean {
        val clean = normalizeHost(host) ?: return false
        return matchesDomainSet(clean, setOf("youtube.com", "youtube-nocookie.com"))
    }

    fun extractYoutubeShortsVideoId(rawUrl: String?): String? {
        if (rawUrl.isNullOrBlank()) return null
        val host = normalizeHost(rawUrl) ?: return null
        if (!isYoutubeHost(host)) return null
        val parsedPath = runCatching { URI(rawUrl).path }.getOrNull() ?: return null
        val m = Regex("""^/shorts/([a-zA-Z0-9_-]{11})(?:[/?#]|$)""").find(parsedPath)
        return m?.groupValues?.getOrNull(1)
    }

    fun isYoutubeShortsFeedUrl(rawUrl: String?): Boolean {
        if (rawUrl.isNullOrBlank()) return false
        val host = normalizeHost(rawUrl) ?: return false
        if (!isYoutubeHost(host)) return false
        val parsedPath = runCatching { URI(rawUrl).path }.getOrNull().orEmpty()
        return parsedPath == "/shorts" || parsedPath.startsWith("/shorts/")
    }

    fun estimateBytesSaved(resourceType: String?): Long = when (resourceType?.lowercase(Locale.ROOT)) {
        "script" -> 45_000L
        "sub_frame", "media", "youtube-ad-payload" -> 96_000L
        "image" -> 32_000L
        "stylesheet", "font" -> 24_000L
        "xmlhttprequest", "fetch", "youtube-ad-scriptlet", "json-prune", "youtube-shorts" -> 28_000L
        "native-tracker" -> 25_000L
        else -> 20_000L
    }

    fun estimateTimeSavedMs(resourceType: String?): Long = when (resourceType?.lowercase(Locale.ROOT)) {
        "script", "sub_frame", "media", "youtube-ad-payload" -> 75L
        "xmlhttprequest", "fetch", "json-prune", "youtube-ad-scriptlet" -> 60L
        "fingerprinting" -> 25L
        else -> 45L
    }

    fun formatDataSaved(bytes: Long): String {
        val safe = bytes.coerceAtLeast(0L)
        return when {
            safe < 1024L -> "$safe B"
            safe < 1024L * 1024L -> String.format(Locale.US, "%.1f KB", safe / 1024.0)
            safe < 1024L * 1024L * 1024L -> String.format(Locale.US, "%.1f MB", safe / (1024.0 * 1024.0))
            else -> String.format(Locale.US, "%.2f GB", safe / (1024.0 * 1024.0 * 1024.0))
        }
    }

    fun formatTimeSaved(ms: Long): String {
        val secs = (ms.coerceAtLeast(0L) / 1000.0)
        return when {
            secs < 60.0 -> "${secs.toInt()} sec"
            secs < 3600.0 -> String.format(Locale.US, "%.1f min", secs / 60.0)
            else -> String.format(Locale.US, "%.1f hrs", secs / 3600.0)
        }
    }

    /**
     * Reduces a multi-locale Accept-Language header or primary tag down to a single primary language
     * (Brave "Prevent fingerprinting via language settings").
     */
    fun buildReducedAcceptLanguage(rawHeaderOrTag: String?, strictEnglishOnly: Boolean = false): String {
        if (strictEnglishOnly) return "en-US,en;q=0.9"
        val (base, region) = parsePrimaryLocaleParts(rawHeaderOrTag)
        if (region == null) {
            return base
        }
        return "$base-$region,$base;q=0.9"
    }

    /**
     * Produces a valid Gecko `intl.accept_languages` preference value (comma-separated BCP-47 tags
     * WITHOUT `;q=` weights). Passing `;q=0.9` into `intl.accept_languages` leaks `"en;q=0.9"` into
     * `navigator.languages`, which triggers anti-bot / reCAPTCHA Enterprise evaluation failures.
     */
    fun buildIntlAcceptLanguagesPref(rawHeaderOrTag: String?, strictEnglishOnly: Boolean = false): String {
        if (strictEnglishOnly) return "en-US, en"
        val (base, region) = parsePrimaryLocaleParts(rawHeaderOrTag)
        if (region == null) {
            return base
        }
        return "$base-$region, $base"
    }

    private fun parsePrimaryLocaleParts(rawHeaderOrTag: String?): Pair<String, String?> {
        val first = rawHeaderOrTag
            ?.split(',')
            ?.firstOrNull()
            ?.substringBefore(';')
            ?.trim()
            ?.replace('_', '-')
            ?.takeIf { it.isNotEmpty() }
            ?: "en-US"
        val parts = first.split('-').filter { it.isNotEmpty() }
        if (parts.isEmpty()) return "en" to "US"
        val base = parts[0].lowercase(Locale.ROOT)
        if (parts.size == 1) {
            return base to null
        }
        val region = parts[1].uppercase(Locale.ROOT)
        return base to region
    }
}
