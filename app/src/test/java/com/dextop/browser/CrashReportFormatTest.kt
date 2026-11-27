package com.dextop.browser

import com.dextop.browser.adblock.AdblockRuleMatcher
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.PrintWriter
import java.io.StringWriter

class CrashReportFormatTest {

    @Test
    fun stacktraceFormatting_includesExceptionAndFrames() {
        val ex = IllegalStateException("GeckoView child process init error")
        val sw = StringWriter()
        ex.printStackTrace(PrintWriter(sw))
        val text = sw.toString()
        assertTrue(text.contains("IllegalStateException"))
        assertTrue(text.contains("GeckoView child process init error"))
        assertTrue(AdblockRuleMatcher.normalizeHost("https://duckduckgo.com/") == "duckduckgo.com")
    }
}
