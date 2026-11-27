package com.dextop.browser.tabs

import org.mozilla.geckoview.GeckoSession
import java.util.UUID

data class ClosedTabRecord(
    val url: String,
    val title: String,
    val isPrivate: Boolean,
    val isDesktopMode: Boolean
)

data class BrowserTab(
    val id: String = UUID.randomUUID().toString(),
    val session: GeckoSession,
    val isPrivate: Boolean = false,
    val isDesktopMode: Boolean = true,
    val title: String = if (isPrivate) "Private Tab" else "New Tab",
    val url: String = "",
    val isLoading: Boolean = false,
    val progress: Int = 0,
    val canGoBack: Boolean = false,
    val canGoForward: Boolean = false,
    val isSecure: Boolean = false,
    val nativeBlockedCount: Int = 0,
    val sessionState: GeckoSession.SessionState? = null
)
