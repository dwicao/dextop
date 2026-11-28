package com.dextop.browser.tabs

import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.util.Base64
import android.util.LruCache
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import java.net.HttpURLConnection
import java.net.URI
import java.net.URL

/**
 * Fetches, decodes (including PNG-in-ICO), and caches website favicons in memory per host/icon URL.
 */
object FaviconLoader {

    private const val MAX_CACHED_ICONS = 96
    private const val TARGET_ICON_PX = 64
    private const val MAX_ICON_BYTES = 512 * 1024
    private const val TIMEOUT_MS = 5_000
    private val PNG_MAGIC = byteArrayOf(
        0x89.toByte(), 0x50, 0x4E, 0x47, 0x0D, 0x0A, 0x1A, 0x0A
    )
    private val PNG_IEND = byteArrayOf(0x49, 0x45, 0x4E, 0x44)

    private val bitmapCache = object : LruCache<String, Bitmap>(MAX_CACHED_ICONS) {}

    fun normalizeOriginKey(rawUrl: String?): String? {
        if (rawUrl.isNullOrBlank()) return null
        return runCatching {
            val uri = URI(rawUrl)
            val scheme = uri.scheme?.lowercase() ?: return null
            if (scheme != "http" && scheme != "https") return null
            val host = uri.host?.lowercase() ?: return null
            val port = if (uri.port > 0) ":${uri.port}" else ""
            "$scheme://$host$port"
        }.getOrNull()
    }

    fun hostOf(rawUrl: String?): String? {
        if (rawUrl.isNullOrBlank()) return null
        return runCatching { URI(rawUrl).host?.lowercase() }.getOrNull()
    }

    fun getCachedForPage(pageUrl: String?): Bitmap? {
        val origin = normalizeOriginKey(pageUrl) ?: return null
        return bitmapCache.get(origin)
    }

    suspend fun loadFavicon(
        pageUrl: String?,
        iconHintUrl: String?,
        isPrivate: Boolean
    ): Bitmap? = withContext(Dispatchers.IO) {
        val originKey = normalizeOriginKey(pageUrl) ?: return@withContext null
        val host = hostOf(pageUrl)

        if (!iconHintUrl.isNullOrBlank()) {
            bitmapCache.get(iconHintUrl)?.let { cached ->
                bitmapCache.put(originKey, cached)
                return@withContext cached
            }
            val fromHint = decodeIconFromUrl(iconHintUrl)
            if (fromHint != null) {
                if (!isPrivate) {
                    bitmapCache.put(iconHintUrl, fromHint)
                }
                bitmapCache.put(originKey, fromHint)
                return@withContext fromHint
            }
        }

        bitmapCache.get(originKey)?.let { return@withContext it }

        val defaultIcoUrl = "$originKey/favicon.ico"
        val directIco = decodeIconFromUrl(defaultIcoUrl)
        if (directIco != null) {
            bitmapCache.put(originKey, directIco)
            return@withContext directIco
        }

        if (!isPrivate && !host.isNullOrBlank()) {
            val fallbackCandidates = listOf(
                "https://icons.duckduckgo.com/ip3/$host.ico",
                "https://www.google.com/s2/favicons?domain=$host&sz=64"
            )
            for (candidate in fallbackCandidates) {
                val bmp = decodeIconFromUrl(candidate)
                if (bmp != null) {
                    bitmapCache.put(originKey, bmp)
                    return@withContext bmp
                }
            }
        }
        null
    }

    private fun decodeIconFromUrl(rawUrl: String): Bitmap? {
        if (rawUrl.startsWith("data:image/", ignoreCase = true)) {
            if (rawUrl.contains("svg", ignoreCase = true)) return null
            val b64 = rawUrl.substringAfter("base64,", "")
            if (b64.isBlank()) return null
            val bytes = runCatching { Base64.decode(b64, Base64.DEFAULT) }.getOrNull() ?: return null
            return decodeIconBytes(bytes)
        }
        if (!rawUrl.startsWith("http://", ignoreCase = true) &&
            !rawUrl.startsWith("https://", ignoreCase = true)
        ) {
            return null
        }
        if (rawUrl.substringBefore('?').endsWith(".svg", ignoreCase = true)) {
            return null
        }

        var conn: HttpURLConnection? = null
        return try {
            conn = (URL(rawUrl).openConnection() as HttpURLConnection).apply {
                instanceFollowRedirects = true
                connectTimeout = TIMEOUT_MS
                readTimeout = TIMEOUT_MS
                setRequestProperty(
                    "User-Agent",
                    "Mozilla/5.0 (Windows NT 10.0; Win64; x64; rv:${com.dextop.browser.BuildConfig.FIREFOX_VERSION}) Gecko/20100101 Firefox/${com.dextop.browser.BuildConfig.FIREFOX_VERSION}"
                )
            }
            if (conn.responseCode !in 200..299) return null
            val ct = conn.contentType.orEmpty()
            if (ct.contains("svg", ignoreCase = true) || ct.contains("html", ignoreCase = true)) {
                return null
            }
            val bytes = conn.inputStream.use { input ->
                val raw = ByteArray(minOf(conn.contentLength.takeIf { it > 0 } ?: MAX_ICON_BYTES, MAX_ICON_BYTES))
                var total = 0
                while (total < raw.size) {
                    val read = input.read(raw, total, raw.size - total)
                    if (read <= 0) break
                    total += read
                }
                raw.copyOf(total)
            }
            decodeIconBytes(bytes)
        } catch (_: Throwable) {
            null
        } finally {
            runCatching { conn?.disconnect() }
        }
    }

    fun decodeIconBytes(bytes: ByteArray): Bitmap? {
        if (bytes.isEmpty()) return null
        val direct = runCatching { BitmapFactory.decodeByteArray(bytes, 0, bytes.size) }.getOrNull()
        val decoded = direct ?: decodeEmbeddedPngFromIco(bytes) ?: return null
        return scaleDownIfNeeded(decoded)
    }

    private fun decodeEmbeddedPngFromIco(bytes: ByteArray): Bitmap? {
        val start = indexOfSequence(bytes, PNG_MAGIC, 0)
        if (start < 0) return null
        val iendPos = indexOfSequence(bytes, PNG_IEND, start + PNG_MAGIC.size)
        val end = if (iendPos > start && iendPos + 8 <= bytes.size) iendPos + 8 else bytes.size
        return runCatching {
            BitmapFactory.decodeByteArray(bytes, start, end - start)
        }.getOrNull()
    }

    private fun indexOfSequence(haystack: ByteArray, needle: ByteArray, fromIndex: Int): Int {
        if (needle.isEmpty() || haystack.size - fromIndex < needle.size) return -1
        outer@ for (i in fromIndex..haystack.size - needle.size) {
            for (j in needle.indices) {
                if (haystack[i + j] != needle[j]) continue@outer
            }
            return i
        }
        return -1
    }

    private fun scaleDownIfNeeded(bmp: Bitmap): Bitmap {
        if (bmp.width <= TARGET_ICON_PX && bmp.height <= TARGET_ICON_PX) return bmp
        return runCatching {
            Bitmap.createScaledBitmap(bmp, TARGET_ICON_PX, TARGET_ICON_PX, true)
        }.getOrDefault(bmp)
    }
}
