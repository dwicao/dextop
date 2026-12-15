package com.dextop.browser.data

import java.net.URLEncoder
import java.nio.charset.StandardCharsets

enum class SearchEngine(
    val label: String,
    val searchUrlTemplate: String,
    val homePageUrl: String
) {
    DUCKDUCKGO("DuckDuckGo", "https://duckduckgo.com/?q=%s", "https://duckduckgo.com/"),
    GOOGLE("Google", "https://www.google.com/search?q=%s", "https://www.google.com/"),
    BRAVE("Brave Search", "https://search.brave.com/search?q=%s", "https://search.brave.com/"),
    STARTPAGE("Startpage", "https://www.startpage.com/sp/search?query=%s", "https://www.startpage.com/")
}

data class BookmarkItem(
    val id: String,
    val title: String,
    val url: String,
    val createdAt: Long = System.currentTimeMillis()
)

data class HistoryEntry(
    val title: String,
    val url: String,
    val visitedAt: Long = System.currentTimeMillis()
)

enum class SuggestionSource {
    BOOKMARK,
    OPEN_TAB,
    HISTORY
}

data class OmniboxSuggestion(
    val title: String,
    val url: String,
    val source: SuggestionSource
)

data class SavedTabRecord(
    val url: String,
    val title: String,
    val isDesktopMode: Boolean = true,
    val isPinned: Boolean = false,
    val sessionStateJson: String? = null
)

data class SavedSessionSnapshot(
    val tabs: List<SavedTabRecord>,
    val activeIndex: Int = 0
)

enum class DownloadStatus {
    QUEUED,
    RUNNING,
    PAUSED,
    COMPLETED,
    FAILED,
    CANCELED
}

data class DownloadChunk(
    val index: Int,
    val startByte: Long,
    val endByte: Long,
    @Volatile var currentByte: Long = startByte
) {
    val isComplete: Boolean get() = endByte >= 0L && currentByte > endByte
    val bytesCompleted: Long get() = (currentByte - startByte).coerceAtLeast(0L)
}

data class DownloadRecord(
    val id: Long,
    val filename: String,
    val url: String,
    val mimeType: String,
    val timestamp: Long = System.currentTimeMillis(),
    val totalBytes: Long = -1L,
    val downloadedBytes: Long = 0L,
    val status: DownloadStatus = DownloadStatus.QUEUED,
    val connections: Int = 1,
    val supportsRange: Boolean = false,
    val speedBytesPerSec: Long = 0L,
    val localPartPath: String = "",
    val savedPathOrUri: String = "",
    val errorMessage: String = "",
    val requestHeaders: Map<String, String> = emptyMap(),
    val isPrivate: Boolean = false,
    /** True for rows synthesized from torrent sessions in the Downloads list. */
    val torrentKind: Boolean = false,
    val torrentInfoHash: String = "",
    val torrentState: String = ""
) {
    val progressPercent: Int
        get() = if (totalBytes > 0L) ((downloadedBytes * 100L) / totalBytes).toInt().coerceIn(0, 100) else 0
}

object UrlResolver {
    private val SCHEME_REGEX = Regex("^[a-zA-Z][a-zA-Z0-9+.-]*://.*")
    private val HOST_WITH_TLD_REGEX =
        Regex("^([a-zA-Z0-9-]+\\.)+[a-zA-Z]{2,}(:\\d+)?(/.*)?$")
    private val LOCALHOST_OR_IP_REGEX =
        Regex("^(localhost|\\d{1,3}(\\.\\d{1,3}){3}|\\[[0-9a-fA-F:]+])(:\\d+)?(/.*)?$")

    const val DEFAULT_HOME_URL = "https://duckduckgo.com/"
    const val BLANK_PAGE_URL = "about:blank"

    fun isBlankNewTabUrl(rawUrl: String?): Boolean {
        val trimmed = rawUrl?.trim().orEmpty()
        return trimmed.isEmpty() ||
            trimmed.equals(BLANK_PAGE_URL, ignoreCase = true) ||
            trimmed.startsWith("$BLANK_PAGE_URL#", ignoreCase = true) ||
            trimmed.startsWith("$BLANK_PAGE_URL?", ignoreCase = true)
    }

    fun resolveNewTabPageUrl(rawInput: String): String {
        val trimmed = rawInput.trim()
        if (trimmed.isEmpty()) return DEFAULT_HOME_URL
        if (trimmed.equals("about:blank", ignoreCase = true) || trimmed.equals("blank", ignoreCase = true)) {
            return BLANK_PAGE_URL
        }
        return resolveInput(trimmed, SearchEngine.DUCKDUCKGO)
    }

    fun resolveInput(rawInput: String, searchEngine: SearchEngine): String {
        val trimmed = rawInput.trim()
        if (trimmed.isEmpty()) return DEFAULT_HOME_URL

        if (trimmed.startsWith("about:", ignoreCase = true) ||
            trimmed.startsWith("data:", ignoreCase = true) ||
            trimmed.startsWith("file:", ignoreCase = true) ||
            trimmed.startsWith("magnet:", ignoreCase = true)
        ) {
            return trimmed
        }

        if (SCHEME_REGEX.matches(trimmed)) {
            return trimmed
        }

        if (!trimmed.contains(' ') &&
            (HOST_WITH_TLD_REGEX.matches(trimmed) || LOCALHOST_OR_IP_REGEX.matches(trimmed))
        ) {
            return if (LOCALHOST_OR_IP_REGEX.matches(trimmed)) {
                "http://$trimmed"
            } else {
                "https://$trimmed"
            }
        }

        val encoded = URLEncoder.encode(trimmed, StandardCharsets.UTF_8.name())
        return searchEngine.searchUrlTemplate.replace("%s", encoded)
    }

    fun displayHost(url: String?): String {
        if (url.isNullOrBlank()) return ""
        val afterScheme = url.substringAfter("://", url)
        return afterScheme.substringBefore('/').substringBefore('?').removePrefix("www.")
    }

    fun buildAddressSuggestions(
        rawQuery: String,
        history: List<HistoryEntry>,
        bookmarks: List<BookmarkItem>,
        openTabs: List<Pair<String, String>> = emptyList(),
        maxResults: Int = 8
    ): List<OmniboxSuggestion> {
        val query = rawQuery.trim().lowercase()

        data class Scored(val suggestion: OmniboxSuggestion, val score: Int, val order: Int)

        val candidates = mutableListOf<Scored>()
        var seq = 0

        fun scoreCandidate(title: String, url: String, source: SuggestionSource, recencyBoost: Int) {
            if (url.isBlank() || url.startsWith("about:blank", ignoreCase = true) || url.startsWith("data:", ignoreCase = true)) {
                return
            }
            val urlLower = url.lowercase()
            val titleLower = title.lowercase()
            val hostLower = displayHost(url).lowercase()
            val sourceBoost = when (source) {
                SuggestionSource.BOOKMARK -> 45
                SuggestionSource.OPEN_TAB -> 30
                SuggestionSource.HISTORY -> 15
            }

            val baseScore = if (query.isEmpty()) {
                when (source) {
                    SuggestionSource.BOOKMARK -> 120
                    SuggestionSource.HISTORY -> 100
                    SuggestionSource.OPEN_TAB -> 80
                }
            } else {
                when {
                    hostLower.startsWith(query) -> 320
                    urlLower.startsWith(query) -> 270
                    hostLower.contains(query) -> 200
                    urlLower.contains(query) -> 150
                    titleLower.startsWith(query) -> 130
                    titleLower.contains(query) -> 100
                    else -> return
                }
            }

            candidates += Scored(
                suggestion = OmniboxSuggestion(
                    title = title.ifBlank { displayHost(url).ifBlank { url } },
                    url = url,
                    source = source
                ),
                score = baseScore + sourceBoost + recencyBoost,
                order = seq++
            )
        }

        bookmarks.forEachIndexed { idx, b ->
            scoreCandidate(b.title, b.url, SuggestionSource.BOOKMARK, (20 - idx).coerceAtLeast(0))
        }
        history.forEachIndexed { idx, h ->
            scoreCandidate(h.title, h.url, SuggestionSource.HISTORY, (30 - idx).coerceAtLeast(0))
        }
        openTabs.forEachIndexed { idx, (title, url) ->
            scoreCandidate(title, url, SuggestionSource.OPEN_TAB, (15 - idx).coerceAtLeast(0))
        }

        val seenUrls = HashSet<String>()
        return candidates
            .sortedWith(compareByDescending<Scored> { it.score }.thenBy { it.order })
            .map { it.suggestion }
            .filter { item ->
                val normKey = item.url.trim().trimEnd('/').lowercase()
                seenUrls.add(normKey)
            }
            .take(maxResults.coerceAtLeast(1))
    }
}
