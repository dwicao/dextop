package com.dextop.browser.data

import android.content.Context
import android.webkit.URLUtil
import com.dextop.browser.DextopApp
import org.mozilla.geckoview.WebResponse
import java.net.URLDecoder
import java.nio.charset.StandardCharsets

object DownloadHelper {
    private val EXT_FILENAME_REGEX = Regex("""filename\*\s*=\s*([^;]+)""", RegexOption.IGNORE_CASE)
    private val PLAIN_FILENAME_REGEX = Regex("""filename\s*=\s*"([^"]+)"|filename\s*=\s*([^;\s]+)""", RegexOption.IGNORE_CASE)

    const val TORRENT_MIME = "application/x-bittorrent"
    const val MAX_TORRENT_BYTES = 16 * 1024 * 1024

    /** True when a response (or URL) denotes a .torrent metainfo file. */
    fun isTorrentDownload(url: String?, contentType: String?, contentDisposition: String? = null): Boolean {
        val mime = contentType?.substringBefore(';')?.trim()?.lowercase()
        if (mime == TORRENT_MIME) return true
        if (extractContentDispositionFilename(contentDisposition)
                ?.endsWith(".torrent", ignoreCase = true) == true
        ) {
            return true
        }
        return url.isTorrentUrl()
    }

    private fun String?.isTorrentUrl(): Boolean {
        val clean = this?.trim()?.lowercase() ?: return false
        val pathPart = clean.substringBefore('#').substringBefore('?')
        return pathPart.endsWith(".torrent")
    }

    /** Reads a response body fully, capped at [MAX_TORRENT_BYTES] (fails beyond it). */
    fun readTorrentBytes(input: java.io.InputStream): ByteArray =
        com.dextop.browser.torrent.TorrentStorage.readAllCapped(input, MAX_TORRENT_BYTES)

    fun enqueueDownload(
        context: Context,
        response: WebResponse,
        @Suppress("UNUSED_PARAMETER") repository: BrowserRepository,
        refererUrl: String? = null,
        isPrivate: Boolean = false
    ): DownloadRecord? {
        val uriString = response.uri
        val hasLiveBody = response.body != null
        val isHttp = uriString.startsWith("http://", ignoreCase = true) ||
            uriString.startsWith("https://", ignoreCase = true)
        val isBlobOrData = uriString.startsWith("blob:", ignoreCase = true) ||
            uriString.startsWith("data:", ignoreCase = true)
        if (!isHttp && !(hasLiveBody && isBlobOrData)) {
            runCatching { response.body?.close() }
            return null
        }

        val contentDisposition = headerIgnoreCase(response.headers, "content-disposition")
        val rawContentType = headerIgnoreCase(response.headers, "content-type")
            ?.substringBefore(';')
            ?.trim()
            ?.ifBlank { null }
            ?: "application/octet-stream"
        val filename = resolveFileName(uriString, contentDisposition, rawContentType)

        val contentLength = headerIgnoreCase(response.headers, "content-length")
            ?.trim()
            ?.toLongOrNull()
            ?.takeIf { it > 0L }
            ?: -1L
        val acceptRanges = headerIgnoreCase(response.headers, "accept-ranges").orEmpty()
        val supportsRange = isHttp && acceptRanges.equals("bytes", ignoreCase = true) && contentLength > 0L
        val etag = headerIgnoreCase(response.headers, "etag").orEmpty()

        val headers = buildOriginRefererHeaders(refererUrl, uriString)

        val app = context.applicationContext as? DextopApp ?: run {
            runCatching { response.body?.close() }
            return null
        }
        val initialStream = response.body?.let { stream ->
            response.setReadTimeoutMillis(60_000L)
            MultiConnectionDownloader.InitialStreamSource(
                stream = stream,
                statusCode = response.statusCode,
                totalBytes = contentLength,
                supportsRange = supportsRange,
                etag = etag,
                contentType = rawContentType
            )
        }
        return app.downloader.enqueue(
            url = uriString,
            filename = filename,
            mimeType = rawContentType,
            headers = headers,
            isPrivate = isPrivate,
            initialStream = initialStream
        )
    }

    fun enqueueDirectUrl(
        context: Context,
        url: String,
        filename: String? = null,
        mimeType: String = "application/octet-stream",
        refererUrl: String? = null,
        isPrivate: Boolean = false,
        onComplete: ((DownloadRecord) -> Unit)? = null
    ): DownloadRecord? {
        if (!url.startsWith("http://", ignoreCase = true) &&
            !url.startsWith("https://", ignoreCase = true)
        ) {
            return null
        }
        val guessed = filename?.takeIf { it.isNotBlank() }
            ?: resolveFileName(url, null, mimeType)
        val headers = buildOriginRefererHeaders(refererUrl, url)
        val app = context.applicationContext as? DextopApp ?: return null
        return app.downloader.enqueue(
            url = url,
            filename = guessed,
            mimeType = mimeType,
            headers = headers,
            isPrivate = isPrivate,
            onComplete = onComplete
        )
    }

    fun extractContentDispositionFilename(contentDisposition: String?): String? {
        if (contentDisposition.isNullOrBlank()) return null
        val extMatch = EXT_FILENAME_REGEX
            .find(contentDisposition)
            ?.groupValues
            ?.getOrNull(1)
            ?.trim()
            ?.trim('"', '\'')
        if (!extMatch.isNullOrBlank()) {
            val encodedPart = if (extMatch.contains("''")) {
                extMatch.substringAfter("''")
            } else {
                extMatch
            }
            val decoded = runCatching {
                URLDecoder.decode(encodedPart, StandardCharsets.UTF_8.name())
            }.getOrDefault(encodedPart).trim()
            if (decoded.isNotBlank()) return decoded
        }

        val plainMatch = PLAIN_FILENAME_REGEX
            .find(contentDisposition)
        val rawPlain = plainMatch?.groupValues?.getOrNull(1)?.takeIf { it.isNotBlank() }
            ?: plainMatch?.groupValues?.getOrNull(2)?.takeIf { it.isNotBlank() }
        return rawPlain?.trim()?.trim('"', '\'')?.takeIf { it.isNotBlank() }
    }

    private fun resolveFileName(url: String, contentDisposition: String?, mimeType: String?): String {
        val fromHeader = extractContentDispositionFilename(contentDisposition)
        if (!fromHeader.isNullOrBlank()) return fromHeader
        return URLUtil.guessFileName(url, contentDisposition, mimeType)
            .ifBlank { "download.bin" }
    }

    private fun buildOriginRefererHeaders(refererUrl: String?, targetUrl: String): Map<String, String> {
        val clean = refererUrl?.trim()?.takeIf {
            it.startsWith("http://", ignoreCase = true) ||
                it.startsWith("https://", ignoreCase = true)
        } ?: return emptyMap()
        return runCatching {
            val refUri = java.net.URI(clean)
            val tgtUri = java.net.URI(targetUrl)
            // Trim cross-origin Referer to origin (scheme://host[:port]/) to avoid leaking paths/queries.
            val sameOrigin = refUri.scheme.equals(tgtUri.scheme, ignoreCase = true) &&
                refUri.host.equals(tgtUri.host, ignoreCase = true) &&
                refUri.port == tgtUri.port
            if (sameOrigin) {
                mapOf("Referer" to clean)
            } else {
                val portPart = if (refUri.port > 0) ":${refUri.port}" else ""
                mapOf("Referer" to "${refUri.scheme}://${refUri.host}$portPart/")
            }
        }.getOrDefault(emptyMap())
    }

    private fun headerIgnoreCase(headers: Map<String, String>, target: String): String? =
        headers.entries.firstOrNull { it.key.equals(target, ignoreCase = true) }?.value
}
