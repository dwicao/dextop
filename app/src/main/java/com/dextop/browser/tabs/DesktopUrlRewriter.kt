package com.dextop.browser.tabs

import java.net.URI
import java.util.Locale

/**
 * Rewrites known mobile-only hosts and query flags (e.g. m.youtube.com, m.facebook.com,
 * id.m.wikipedia.org, m.detik.com, ?m=1) to their canonical desktop URLs when Desktop Mode is ON.
 */
object DesktopUrlRewriter {

    private val HOST_OVERRIDES = mapOf(
        "m.youtube.com" to "www.youtube.com",
        "m.facebook.com" to "www.facebook.com",
        "mobile.facebook.com" to "www.facebook.com",
        "touch.facebook.com" to "www.facebook.com",
        "mobile.twitter.com" to "x.com",
        "mobile.x.com" to "x.com",
        "m.imdb.com" to "www.imdb.com",
        "m.reddit.com" to "www.reddit.com",
        "m.vk.com" to "vk.com",
        "m.tokopedia.com" to "www.tokopedia.com",
        "m.bukalapak.com" to "www.bukalapak.com",
        "m.detik.com" to "www.detik.com",
        "m.kompas.com" to "www.kompas.com",
        "m.liputan6.com" to "www.liputan6.com",
        "m.tribunnews.com" to "www.tribunnews.com",
        "m.okezone.com" to "www.okezone.com",
        "m.kapanlagi.com" to "www.kapanlagi.com",
        "m.viva.co.id" to "www.viva.co.id",
        "m.suara.com" to "www.suara.com",
        "m.merdeka.com" to "www.merdeka.com",
        "m.bola.net" to "www.bola.net",
        "m.bola.com" to "www.bola.com",
        "m.cnnindonesia.com" to "www.cnnindonesia.com",
        "m.cnbcindonesia.com" to "www.cnbcindonesia.com",
        "m.vidio.com" to "www.vidio.com"
    )

    private val WIKIMEDIA_MOBILE_HOST_REGEX =
        Regex("^([a-z0-9-]+)\\.m\\.(wikipedia|wikibooks|wiktionary|wikiquote|wikisource|wikinews|wikiversity|wikivoyage)\\.org$")

    private val NON_MOBILE_M_PREFIXES = setOf(
        "m.media-amazon.com",
        "m.ssl-images-amazon.com",
        "m.stripe.network",
        "m.imgur.com"
    )

    fun rewriteToDesktopIfNeeded(rawUrl: String): String {
        if (!rawUrl.startsWith("http://", ignoreCase = true) &&
            !rawUrl.startsWith("https://", ignoreCase = true)
        ) {
            return rawUrl
        }

        val parsed = runCatching { URI(rawUrl) }.getOrNull() ?: return rawUrl
        val host = parsed.host?.lowercase(Locale.ROOT) ?: return rawUrl

        val newHost = when {
            HOST_OVERRIDES.containsKey(host) -> HOST_OVERRIDES[host]
            WIKIMEDIA_MOBILE_HOST_REGEX.matches(host) ->
                host.replaceFirst(".m.", ".")
            host.startsWith("m.") &&
                host.count { it == '.' } >= 2 &&
                !NON_MOBILE_M_PREFIXES.contains(host) &&
                !host.startsWith("m.cdn.") &&
                !host.startsWith("m.static.") &&
                !host.startsWith("m.assets.") &&
                !host.startsWith("m.api.") ->
                "www.${host.removePrefix("m.")}"
            else -> null
        }

        val query = parsed.rawQuery
        val cleanedQuery = if (!query.isNullOrEmpty() && (query == "m=1" || query.contains("&m=1") || query.contains("m=1&"))) {
            query.split("&")
                .filterNot { it == "m=1" }
                .joinToString("&")
                .ifEmpty { null }
        } else {
            query
        }

        if (newHost == null && cleanedQuery == query) {
            return rawUrl
        }

        return buildString {
            append(parsed.scheme)
            append("://")
            parsed.rawUserInfo?.takeIf { it.isNotEmpty() }?.let {
                append(it).append('@')
            }
            val effectiveHost = newHost ?: parsed.host
            if (effectiveHost.contains(':') && !effectiveHost.startsWith("[")) {
                append('[').append(effectiveHost).append(']')
            } else {
                append(effectiveHost)
            }
            if (parsed.port > 0) {
                append(':').append(parsed.port)
            }
            append(parsed.rawPath.orEmpty())
            if (!cleanedQuery.isNullOrEmpty()) {
                append('?').append(cleanedQuery)
            }
            parsed.rawFragment?.let {
                append('#').append(it)
            }
        }
    }
}
