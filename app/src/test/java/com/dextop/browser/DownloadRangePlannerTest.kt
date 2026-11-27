package com.dextop.browser

import com.dextop.browser.data.DownloadRangePlanner
import org.junit.Assert.assertEquals
import org.junit.Test

class DownloadRangePlannerTest {

    @Test
    fun computeChunks_splitsLargeRangeSupportedDownloadsIntoContiguousChunks() {
        val total = 10_000_000L
        val chunks = DownloadRangePlanner.computeChunks(totalBytes = total, supportsRange = true, maxConnections = 4)
        assertEquals(4, chunks.size)
        assertEquals(0L, chunks.first().startByte)
        assertEquals(total - 1L, chunks.last().endByte)
        for (i in 0 until chunks.size - 1) {
            assertEquals(chunks[i].endByte + 1L, chunks[i + 1].startByte)
        }
        val coveredBytes = chunks.sumOf { it.endByte - it.startByte + 1L }
        assertEquals(total, coveredBytes)
    }

    @Test
    fun computeChunks_usesSingleConnectionWhenRangeUnsupportedOrSmallFile() {
        val noRange = DownloadRangePlanner.computeChunks(totalBytes = 10_000_000L, supportsRange = false)
        assertEquals(1, noRange.size)
        assertEquals(0L, noRange[0].startByte)
        assertEquals(9_999_999L, noRange[0].endByte)

        val small = DownloadRangePlanner.computeChunks(totalBytes = 100_000L, supportsRange = true)
        assertEquals(1, small.size)
    }

    @Test
    fun formattingHelpers_produceReadableSizesAndEta() {
        assertEquals("512 B", DownloadRangePlanner.formatBytes(512L))
        assertEquals("1.5 KB", DownloadRangePlanner.formatBytes(1536L))
        assertEquals("2.0 MB/s", DownloadRangePlanner.formatSpeed(2L * 1024L * 1024L))
        assertEquals("2m 5s", DownloadRangePlanner.formatEta(125_000L, 1_000L))
    }
}
