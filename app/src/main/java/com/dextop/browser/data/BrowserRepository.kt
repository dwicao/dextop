package com.dextop.browser.data

import android.content.Context
import android.content.SharedPreferences
import com.dextop.browser.dex.DesktopModePreference
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import org.json.JSONArray
import org.json.JSONObject
import java.util.UUID
import java.util.concurrent.Executors

/**
 * Lightweight local persistence for bookmarks, browsing history, downloads, and DeX preferences.
 */
class BrowserRepository(context: Context) {

    companion object {
        private const val PREFS_NAME = "dextop_browser_data"
        private const val KEY_BOOKMARKS = "bookmarks_json"
        private const val KEY_HISTORY = "history_json"
        private const val KEY_DOWNLOADS = "downloads_json"
        private const val KEY_SEARCH_ENGINE = "search_engine"
        private const val KEY_HOME_URL = "home_url"
        private const val KEY_DESKTOP_MODE_PREF = "desktop_mode_pref"
        private const val KEY_SHOW_BOOKMARKS_BAR = "show_bookmarks_bar"
        private const val KEY_SAVED_TABS = "saved_open_tabs_json"
        private const val MAX_HISTORY_ITEMS = 300
        private const val MAX_DOWNLOAD_ITEMS = 100
        private const val MAX_SAVED_TABS = 40
        private const val MAX_SESSION_STATE_CHARS = 131_072
    }

    private val prefs: SharedPreferences =
        context.applicationContext.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
    private val downloadsLock = Any()
    private val persistExecutor = Executors.newSingleThreadExecutor()

    private val _bookmarks = MutableStateFlow(loadBookmarks())
    val bookmarks: StateFlow<List<BookmarkItem>> = _bookmarks.asStateFlow()

    private val _history = MutableStateFlow(loadHistory())
    val history: StateFlow<List<HistoryEntry>> = _history.asStateFlow()

    private val _downloads = MutableStateFlow(loadDownloads())
    val downloads: StateFlow<List<DownloadRecord>> = _downloads.asStateFlow()

    var searchEngine: SearchEngine
        get() = runCatching {
            SearchEngine.valueOf(prefs.getString(KEY_SEARCH_ENGINE, SearchEngine.DUCKDUCKGO.name)!!)
        }.getOrDefault(SearchEngine.DUCKDUCKGO)
        set(value) {
            prefs.edit().putString(KEY_SEARCH_ENGINE, value.name).apply()
        }

    var homeUrl: String
        get() = prefs.getString(KEY_HOME_URL, UrlResolver.DEFAULT_HOME_URL) ?: UrlResolver.DEFAULT_HOME_URL
        set(value) {
            prefs.edit().putString(KEY_HOME_URL, value.ifBlank { UrlResolver.DEFAULT_HOME_URL }).apply()
        }

    var desktopModePreference: DesktopModePreference
        get() = runCatching {
            DesktopModePreference.valueOf(
                prefs.getString(KEY_DESKTOP_MODE_PREF, DesktopModePreference.AUTO_DEX.name)!!
            )
        }.getOrDefault(DesktopModePreference.AUTO_DEX)
        set(value) {
            prefs.edit().putString(KEY_DESKTOP_MODE_PREF, value.name).apply()
        }

    var showBookmarksBar: Boolean
        get() = prefs.getBoolean(KEY_SHOW_BOOKMARKS_BAR, true)
        set(value) {
            prefs.edit().putBoolean(KEY_SHOW_BOOKMARKS_BAR, value).apply()
        }

    init {
        if (!prefs.contains(KEY_BOOKMARKS)) {
            seedDefaultBookmarks()
        }
    }

    private fun seedDefaultBookmarks() {
        val defaults = listOf(
            BookmarkItem(UUID.randomUUID().toString(), "DuckDuckGo", "https://duckduckgo.com/"),
            BookmarkItem(UUID.randomUUID().toString(), "Wikipedia", "https://en.wikipedia.org/"),
            BookmarkItem(UUID.randomUUID().toString(), "GitHub", "https://github.com/"),
            BookmarkItem(UUID.randomUUID().toString(), "YouTube", "https://www.youtube.com/")
        )
        saveBookmarks(defaults)
    }

    fun isBookmarked(url: String?): Boolean {
        if (url.isNullOrBlank()) return false
        return _bookmarks.value.any { it.url.equals(url, ignoreCase = true) }
    }

    fun toggleBookmark(title: String, url: String): Boolean {
        if (url.isBlank() || url.startsWith("about:")) return false
        val current = _bookmarks.value.toMutableList()
        val existingIdx = current.indexOfFirst { it.url.equals(url, ignoreCase = true) }
        val added = if (existingIdx >= 0) {
            current.removeAt(existingIdx)
            false
        } else {
            current.add(
                0,
                BookmarkItem(
                    id = UUID.randomUUID().toString(),
                    title = title.ifBlank { UrlResolver.displayHost(url).ifBlank { url } },
                    url = url
                )
            )
            true
        }
        saveBookmarks(current)
        return added
    }

    fun removeBookmark(id: String) {
        val updated = _bookmarks.value.filterNot { it.id == id }
        saveBookmarks(updated)
    }

    private fun saveBookmarks(items: List<BookmarkItem>) {
        _bookmarks.value = items
        persistExecutor.execute {
            val arr = JSONArray()
            items.forEach { item ->
                arr.put(JSONObject().apply {
                    put("id", item.id)
                    put("title", item.title)
                    put("url", item.url)
                    put("createdAt", item.createdAt)
                })
            }
            prefs.edit().putString(KEY_BOOKMARKS, arr.toString()).apply()
        }
    }

    private fun loadBookmarks(): List<BookmarkItem> {
        val raw = prefs.getString(KEY_BOOKMARKS, null) ?: return emptyList()
        return runCatching {
            val arr = JSONArray(raw)
            buildList {
                for (i in 0 until arr.length()) {
                    val obj = arr.getJSONObject(i)
                    add(
                        BookmarkItem(
                            id = obj.optString("id", UUID.randomUUID().toString()),
                            title = obj.optString("title"),
                            url = obj.optString("url"),
                            createdAt = obj.optLong("createdAt", 0L)
                        )
                    )
                }
            }
        }.getOrDefault(emptyList())
    }

    fun recordVisit(title: String, url: String) {
        if (url.isBlank() || url.startsWith("about:") || url.startsWith("data:")) return
        val cleanTitle = title.ifBlank { UrlResolver.displayHost(url).ifBlank { url } }
        val current = _history.value.toMutableList()
        current.removeAll { it.url == url }
        current.add(0, HistoryEntry(title = cleanTitle, url = url))
        val trimmed = current.take(MAX_HISTORY_ITEMS)
        saveHistory(trimmed)
    }

    fun clearHistory() {
        saveHistory(emptyList())
    }

    private fun saveHistory(items: List<HistoryEntry>) {
        _history.value = items
        persistExecutor.execute {
            val arr = JSONArray()
            items.forEach { item ->
                arr.put(JSONObject().apply {
                    put("title", item.title)
                    put("url", item.url)
                    put("visitedAt", item.visitedAt)
                })
            }
            prefs.edit().putString(KEY_HISTORY, arr.toString()).apply()
        }
    }

    private fun loadHistory(): List<HistoryEntry> {
        val raw = prefs.getString(KEY_HISTORY, null) ?: return emptyList()
        return runCatching {
            val arr = JSONArray(raw)
            buildList {
                for (i in 0 until arr.length()) {
                    val obj = arr.getJSONObject(i)
                    add(
                        HistoryEntry(
                            title = obj.optString("title"),
                            url = obj.optString("url"),
                            visitedAt = obj.optLong("visitedAt", 0L)
                        )
                    )
                }
            }
        }.getOrDefault(emptyList())
    }

    fun recordDownload(record: DownloadRecord) {
        synchronized(downloadsLock) {
            val filtered = _downloads.value.filterNot { it.id == record.id }
            val updated = (listOf(record) + filtered).take(MAX_DOWNLOAD_ITEMS)
            saveDownloadsLocked(updated)
        }
    }

    fun updateDownload(record: DownloadRecord) {
        synchronized(downloadsLock) {
            val current = _downloads.value.toMutableList()
            val idx = current.indexOfFirst { it.id == record.id }
            if (idx >= 0) {
                current[idx] = record
            } else {
                current.add(0, record)
            }
            saveDownloadsLocked(current.take(MAX_DOWNLOAD_ITEMS))
        }
    }

    fun removeDownload(id: Long) {
        synchronized(downloadsLock) {
            saveDownloadsLocked(_downloads.value.filterNot { it.id == id })
        }
    }

    @Volatile
    private var lastSavedTabsPayload: String? = null

    fun saveOpenTabsSession(snapshot: SavedSessionSnapshot) {
        persistExecutor.execute {
            val trimmed = snapshot.tabs.take(MAX_SAVED_TABS)
            val arr = JSONArray()
            trimmed.forEach { tab ->
                arr.put(JSONObject().apply {
                    put("url", tab.url)
                    put("title", tab.title)
                    put("isDesktopMode", tab.isDesktopMode)
                    put("isPinned", tab.isPinned)
                    val safeState = tab.sessionStateJson?.takeIf { it.length <= MAX_SESSION_STATE_CHARS }
                    if (!safeState.isNullOrBlank()) {
                        put("sessionStateJson", safeState)
                    }
                })
            }
            val root = JSONObject().apply {
                put("activeIndex", snapshot.activeIndex.coerceIn(0, (trimmed.size - 1).coerceAtLeast(0)))
                put("tabs", arr)
            }
            val json = root.toString()
            if (json != lastSavedTabsPayload) {
                lastSavedTabsPayload = json
                prefs.edit().putString(KEY_SAVED_TABS, json).apply()
            }
        }
    }

    fun loadOpenTabsSession(): SavedSessionSnapshot? {
        val raw = prefs.getString(KEY_SAVED_TABS, null) ?: return null
        return runCatching {
            val root = JSONObject(raw)
            val arr = root.optJSONArray("tabs") ?: return null
            val tabs = buildList {
                for (i in 0 until arr.length()) {
                    val obj = arr.optJSONObject(i) ?: continue
                    val url = obj.optString("url", "").trim()
                    val stateJson = obj.optString("sessionStateJson", "").takeIf { it.isNotBlank() }
                    if (url.isBlank() && stateJson == null) continue
                    add(
                        SavedTabRecord(
                            url = url,
                            title = obj.optString("title", ""),
                            isDesktopMode = obj.optBoolean("isDesktopMode", true),
                            isPinned = obj.optBoolean("isPinned", false),
                            sessionStateJson = stateJson
                        )
                    )
                }
            }
            if (tabs.isEmpty()) return null
            SavedSessionSnapshot(
                tabs = tabs,
                activeIndex = root.optInt("activeIndex", 0).coerceIn(0, tabs.lastIndex)
            )
        }.getOrNull()
    }

    private fun saveDownloadsLocked(items: List<DownloadRecord>) {
        _downloads.value = items
        val publicOnly = items.filterNot { it.isPrivate }
        val arr = JSONArray()
        publicOnly.forEach { item ->
            arr.put(JSONObject().apply {
                put("id", item.id)
                put("filename", item.filename)
                put("url", item.url)
                put("mimeType", item.mimeType)
                put("timestamp", item.timestamp)
                put("totalBytes", item.totalBytes)
                put("downloadedBytes", item.downloadedBytes)
                put("status", item.status.name)
                put("connections", item.connections)
                put("supportsRange", item.supportsRange)
                put("localPartPath", item.localPartPath)
                put("savedPathOrUri", item.savedPathOrUri)
                put("errorMessage", item.errorMessage)
                put("isPrivate", false)
                if (item.requestHeaders.isNotEmpty()) {
                    put("requestHeaders", JSONObject(item.requestHeaders))
                }
            })
        }
        prefs.edit().putString(KEY_DOWNLOADS, arr.toString()).apply()
    }

    private fun loadDownloads(): List<DownloadRecord> {
        val raw = prefs.getString(KEY_DOWNLOADS, null) ?: return emptyList()
        return runCatching {
            val arr = JSONArray(raw)
            buildList {
                for (i in 0 until arr.length()) {
                    val obj = arr.getJSONObject(i)
                    val rawStatus = obj.optString("status", DownloadStatus.COMPLETED.name)
                    val parsedStatus = runCatching { DownloadStatus.valueOf(rawStatus) }
                        .getOrDefault(DownloadStatus.PAUSED)
                    val normalizedStatus = if (
                        parsedStatus == DownloadStatus.RUNNING || parsedStatus == DownloadStatus.QUEUED
                    ) {
                        DownloadStatus.PAUSED
                    } else {
                        parsedStatus
                    }
                    val headerMap = mutableMapOf<String, String>()
                    obj.optJSONObject("requestHeaders")?.let { hObj ->
                        hObj.keys().forEach { k -> headerMap[k] = hObj.optString(k) }
                    }
                    add(
                        DownloadRecord(
                            id = obj.optLong("id", 0L),
                            filename = obj.optString("filename"),
                            url = obj.optString("url"),
                            mimeType = obj.optString("mimeType"),
                            timestamp = obj.optLong("timestamp", 0L),
                            totalBytes = obj.optLong("totalBytes", -1L),
                            downloadedBytes = obj.optLong("downloadedBytes", 0L),
                            status = normalizedStatus,
                            connections = obj.optInt("connections", 1),
                            supportsRange = obj.optBoolean("supportsRange", false),
                            localPartPath = obj.optString("localPartPath", ""),
                            savedPathOrUri = obj.optString("savedPathOrUri", ""),
                            errorMessage = obj.optString("errorMessage", ""),
                            requestHeaders = headerMap,
                            isPrivate = obj.optBoolean("isPrivate", false)
                        )
                    )
                }
            }
        }.getOrDefault(emptyList())
    }
}
