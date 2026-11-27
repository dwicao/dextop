package com.dextop.browser.data

import android.content.Context
import android.webkit.URLUtil
import com.dextop.browser.DextopApp
import org.mozilla.geckoview.WebResponse

object DownloadHelper {

    fun enqueueDownload(
        context: Context,
        response: WebResponse,
        @Suppress("UNUSED_PARAMETER") repository: BrowserRepository
    ): DownloadRecord? {
        val uriString = response.uri
        if (!uriString.startsWith("http://", ignoreCase = true) &&
            !uriString.startsWith("https://", ignoreCase = true)
        ) {
            return null
        }

        val contentDisposition = headerIgnoreCase(response.headers, "content-disposition")
        val contentType = headerIgnoreCase(response.headers, "content-type") ?: "application/octet-stream"
        val filename = URLUtil.guessFileName(uriString, contentDisposition, contentType)
            .ifBlank { "download.bin" }

        val headers = buildMap {
            headerIgnoreCase(response.headers, "cookie")?.let { put("Cookie", it) }
            headerIgnoreCase(response.headers, "user-agent")?.let { put("User-Agent", it) }
            headerIgnoreCase(response.headers, "referer")?.let { put("Referer", it) }
        }

        val app = context.applicationContext as? DextopApp ?: return null
        return app.downloader.enqueue(
            url = uriString,
            filename = filename,
            mimeType = contentType,
            headers = headers
        )
    }

    fun enqueueDirectUrl(
        context: Context,
        url: String,
        filename: String? = null,
        mimeType: String = "application/octet-stream",
        onComplete: ((DownloadRecord) -> Unit)? = null
    ): DownloadRecord? {
        if (!url.startsWith("http://", ignoreCase = true) &&
            !url.startsWith("https://", ignoreCase = true)
        ) {
            return null
        }
        val guessed = filename?.takeIf { it.isNotBlank() }
            ?: URLUtil.guessFileName(url, null, mimeType).ifBlank { "download.bin" }
        val app = context.applicationContext as? DextopApp ?: return null
        return app.downloader.enqueue(
            url = url,
            filename = guessed,
            mimeType = mimeType,
            onComplete = onComplete
        )
    }

    private fun headerIgnoreCase(headers: Map<String, String>, target: String): String? =
        headers.entries.firstOrNull { it.key.equals(target, ignoreCase = true) }?.value
}
