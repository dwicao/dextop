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
            trimmed.substringBefore('/').substringBefore(':').substringBefore('?')
        }
        val clean = candidate.trimStart('.').trimEnd('.')
        if (clean.isEmpty() || clean.contains(' ') || !clean.contains('.')) {
            return null
        }
        return clean
    }

    private fun extractHostFallback(url: String): String {
        val afterScheme = url.substringAfter("://", url)
        return afterScheme.substringBefore('/').substringBefore(':').substringBefore('?')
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
}
