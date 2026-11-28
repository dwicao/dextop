package com.dextop.browser.data

import java.util.Locale

/**
 * Pure chunk planner & formatting utilities for multi-connection HTTP Range downloads.
 */
object DownloadRangePlanner {

    const val DEFAULT_MAX_CONNECTIONS = 4
    const val MIN_CHUNK_SIZE_BYTES = 262_144L // 256 KiB

    fun computeChunks(
        totalBytes: Long,
        supportsRange: Boolean,
        maxConnections: Int = DEFAULT_MAX_CONNECTIONS,
        minChunkBytes: Long = MIN_CHUNK_SIZE_BYTES
    ): List<DownloadChunk> {
        if (totalBytes <= 0L) {
            return listOf(DownloadChunk(index = 0, startByte = 0L, endByte = -1L, currentByte = 0L))
        }
        if (!supportsRange || maxConnections <= 1 || totalBytes < minChunkBytes * 2L) {
            return listOf(DownloadChunk(index = 0, startByte = 0L, endByte = totalBytes - 1L, currentByte = 0L))
        }

        val maxBySize = (totalBytes / minChunkBytes).toInt().coerceAtLeast(1)
        val count = minOf(maxConnections, maxBySize)
        val baseSize = totalBytes / count

        return buildList(count) {
            var offset = 0L
            for (i in 0 until count) {
                val end = if (i == count - 1) totalBytes - 1L else offset + baseSize - 1L
                add(DownloadChunk(index = i, startByte = offset, endByte = end, currentByte = offset))
                offset = end + 1L
            }
        }
    }

    fun isValidResumeChunkSet(chunks: List<DownloadChunk>, totalBytes: Long): Boolean {
        if (chunks.isEmpty() || totalBytes <= 0L) return false
        var expectedOffset = 0L
        for (i in chunks.indices) {
            val c = chunks[i]
            if (c.index != i) return false
            if (c.startByte != expectedOffset) return false
            if (c.endByte < c.startByte) return false
            if (c.currentByte < c.startByte || c.currentByte > c.endByte + 1L) return false
            expectedOffset = c.endByte + 1L
        }
        return expectedOffset == totalBytes
    }

    fun sumDownloadedBytes(chunks: List<DownloadChunk>): Long {
        return chunks.sumOf { it.bytesCompleted }
    }

    fun formatBytes(bytes: Long): String {
        if (bytes < 0L) return "Unknown"
        if (bytes < 1024L) return "$bytes B"
        val kb = bytes / 1024.0
        if (kb < 1024.0) return String.format(Locale.US, "%.1f KB", kb)
        val mb = kb / 1024.0
        if (mb < 1024.0) return String.format(Locale.US, "%.1f MB", mb)
        val gb = mb / 1024.0
        return String.format(Locale.US, "%.2f GB", gb)
    }

    fun formatSpeed(bytesPerSec: Long): String {
        return if (bytesPerSec <= 0L) "" else "${formatBytes(bytesPerSec)}/s"
    }

    fun formatEta(remainingBytes: Long, speedBytesPerSec: Long): String {
        if (remainingBytes <= 0L || speedBytesPerSec <= 0L) return ""
        val sec = remainingBytes / speedBytesPerSec
        val m = sec / 60
        val s = sec % 60
        return if (m > 0) "${m}m ${s}s" else "${s}s"
    }

    fun parseContentRangeTotal(contentRangeHeader: String?): Long {
        if (contentRangeHeader.isNullOrBlank()) return -1L
        val totalPart = contentRangeHeader.substringAfter('/', "").trim()
        if (totalPart.isEmpty() || totalPart == "*") return -1L
        return totalPart.toLongOrNull()?.takeIf { it > 0L } ?: -1L
    }

    fun isUnexpectedHtmlResponse(
        expectedFilename: String,
        expectedMimeType: String?,
        responseContentType: String?
    ): Boolean {
        val actual = responseContentType?.substringBefore(';')?.trim()?.lowercase(Locale.US).orEmpty()
        if (actual != "text/html" && actual != "application/xhtml+xml") {
            return false
        }
        val expectedMime = expectedMimeType?.substringBefore(';')?.trim()?.lowercase(Locale.US).orEmpty()
        if (expectedMime == "text/html" || expectedMime == "application/xhtml+xml") {
            return false
        }
        val ext = expectedFilename.substringAfterLast('.', "").lowercase(Locale.US)
        return ext !in setOf("html", "htm", "xhtml", "mhtml")
    }
}
