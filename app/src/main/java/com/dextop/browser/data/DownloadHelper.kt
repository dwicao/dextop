package com.dextop.browser.data

import android.app.DownloadManager
import android.content.Context
import android.net.Uri
import android.os.Environment
import android.webkit.URLUtil
import org.mozilla.geckoview.WebResponse

object DownloadHelper {

    fun enqueueDownload(
        context: Context,
        response: WebResponse,
        repository: BrowserRepository
    ): DownloadRecord? {
        val uriString = response.uri
        if (!uriString.startsWith("http://", ignoreCase = true) &&
            !uriString.startsWith("https://", ignoreCase = true)
        ) {
            return null
        }

        val contentDisposition = response.headers["content-disposition"]
        val contentType = response.headers["content-type"] ?: "application/octet-stream"
        val filename = URLUtil.guessFileName(uriString, contentDisposition, contentType)
            .ifBlank { "download.bin" }

        val request = DownloadManager.Request(Uri.parse(uriString)).apply {
            setTitle(filename)
            setDescription(UrlResolver.displayHost(uriString))
            setMimeType(contentType)
            setNotificationVisibility(DownloadManager.Request.VISIBILITY_VISIBLE_NOTIFY_COMPLETED)
            setDestinationInExternalPublicDir(Environment.DIRECTORY_DOWNLOADS, filename)
            response.headers["cookie"]?.let { addRequestHeader("Cookie", it) }
            response.headers["user-agent"]?.let { addRequestHeader("User-Agent", it) }
        }

        val dm = context.getSystemService(Context.DOWNLOAD_SERVICE) as? DownloadManager ?: return null
        val id = dm.enqueue(request)
        val record = DownloadRecord(
            id = id,
            filename = filename,
            url = uriString,
            mimeType = contentType
        )
        repository.recordDownload(record)
        return record
    }
}
