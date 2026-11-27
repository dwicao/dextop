package com.dextop.browser

import com.dextop.browser.data.SearchEngine
import com.dextop.browser.data.UrlResolver
import org.junit.Assert.assertEquals
import org.junit.Test

class UrlResolverTest {

    @Test
    fun resolveInput_handlesUrlsHostsLocalhostAndSearchQueries() {
        assertEquals(
            "https://mozilla.org/en-US/",
            UrlResolver.resolveInput("https://mozilla.org/en-US/", SearchEngine.DUCKDUCKGO)
        )
        assertEquals(
            "https://github.com/dwicao",
            UrlResolver.resolveInput("github.com/dwicao", SearchEngine.DUCKDUCKGO)
        )
        assertEquals(
            "http://localhost:8080/app",
            UrlResolver.resolveInput("localhost:8080/app", SearchEngine.DUCKDUCKGO)
        )
        assertEquals(
            "https://duckduckgo.com/?q=samsung+dex+browser",
            UrlResolver.resolveInput("samsung dex browser", SearchEngine.DUCKDUCKGO)
        )
        assertEquals(
            "about:config",
            UrlResolver.resolveInput("about:config", SearchEngine.GOOGLE)
        )
    }

    @Test
    fun displayHost_stripsSchemeAndWww() {
        assertEquals("en.wikipedia.org", UrlResolver.displayHost("https://en.wikipedia.org/wiki/Main_Page"))
        assertEquals("youtube.com", UrlResolver.displayHost("https://www.youtube.com/watch?v=123"))
    }
}
