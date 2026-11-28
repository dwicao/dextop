package com.dextop.browser

import com.dextop.browser.extensions.ExtensionManager
import com.dextop.browser.tabs.FaviconLoader
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class FaviconAndExtensionTest {

    @Test
    fun faviconLoader_normalizesOriginAndHost() {
        assertEquals(
            "https://www.youtube.com",
            FaviconLoader.normalizeOriginKey("https://www.youtube.com/watch?v=dQw4w9WgXcQ")
        )
        assertEquals(
            "http://localhost:8080",
            FaviconLoader.normalizeOriginKey("http://localhost:8080/dashboard")
        )
        assertNull(FaviconLoader.normalizeOriginKey("about:blank"))
        assertEquals("github.com", FaviconLoader.hostOf("https://github.com/dwicao/dextop"))
    }

    @Test
    fun extensionManager_detectsXpiDownloadsAndMimeTypes() {
        assertTrue(
            ExtensionManager.isXpiDownload(
                "https://addons.mozilla.org/firefox/downloads/file/4421/ublock_origin-1.60.0.xpi?src=dp",
                "application/octet-stream"
            )
        )
        assertTrue(
            ExtensionManager.isXpiDownload(
                "https://example.com/download?id=1",
                "application/x-xpinstall"
            )
        )
        assertFalse(
            ExtensionManager.isXpiDownload(
                "https://example.com/archive.zip",
                "application/zip"
            )
        )
    }
}
