package com.dextop.browser.data

import java.net.URLEncoder
import java.nio.charset.StandardCharsets

enum class SearchEngine(val label: String, val searchUrlTemplate: String) {
    DUCKDUCKGO("DuckDuckGo", "https://duckduckgo.com/?q=%s"),
    GOOGLE("Google", "https://www.google.com/search?q=%s"),
    BRAVE("Brave Search", "https://search.brave.com/search?q=%s"),
    STARTPAGE("Startpage", "https://www.startpage.com/sp/search?query=%s")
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
    var currentByte: Long = startByte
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
    val requestHeaders: Map<String, String> = emptyMap()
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

    fun resolveInput(rawInput: String, searchEngine: SearchEngine): String {
        val trimmed = rawInput.trim()
        if (trimmed.isEmpty()) return DEFAULT_HOME_URL

        if (trimmed.startsWith("about:", ignoreCase = true) ||
            trimmed.startsWith("data:", ignoreCase = true) ||
            trimmed.startsWith("file:", ignoreCase = true)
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
}
