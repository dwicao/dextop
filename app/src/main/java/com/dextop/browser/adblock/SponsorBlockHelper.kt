package com.dextop.browser.adblock

import org.json.JSONArray
import java.nio.charset.StandardCharsets
import java.security.MessageDigest

data class SponsorSegment(
    val uuid: String,
    val category: String,
    val actionType: String,
    val startSeconds: Double,
    val endSeconds: Double
) {
    fun containsTime(seconds: Double, bufferSeconds: Double = 0.35): Boolean {
        return endSeconds - startSeconds >= 0.5 &&
            seconds >= startSeconds &&
            seconds < (endSeconds - bufferSeconds)
    }
}

/**
 * Pure-Kotlin SponsorBlock utilities (privacy SHA-256 4-char prefix, response parsing,
 * and playback skip matching). Mirrors the runtime WebExtension implementation.
 */
object SponsorBlockHelper {

    fun sha256Prefix4(videoId: String): String {
        val digest = MessageDigest.getInstance("SHA-256")
            .digest(videoId.toByteArray(StandardCharsets.UTF_8))
        return buildString(4) {
            for (i in 0 until 2) {
                val hex = (digest[i].toInt() and 0xFF).toString(16).padStart(2, '0')
                append(hex)
            }
        }
    }

    fun parseSegmentsResponse(jsonText: String, targetVideoId: String): List<SponsorSegment> {
        if (jsonText.isBlank() || targetVideoId.isBlank()) return emptyList()
        val array = runCatching { JSONArray(jsonText) }.getOrNull() ?: return emptyList()
        for (i in 0 until array.length()) {
            val item = array.optJSONObject(i) ?: continue
            if (item.optString("videoID") != targetVideoId) continue
            val segArr = item.optJSONArray("segments") ?: return emptyList()
            return buildList {
                for (j in 0 until segArr.length()) {
                    val segObj = segArr.optJSONObject(j) ?: continue
                    val bounds = segObj.optJSONArray("segment") ?: continue
                    if (bounds.length() < 2) continue
                    val start = bounds.optDouble(0, -1.0)
                    val end = bounds.optDouble(1, -1.0)
                    if (start < 0.0 || end <= start) continue
                    add(
                        SponsorSegment(
                            uuid = segObj.optString("UUID", "$start-$end"),
                            category = segObj.optString("category", "sponsor"),
                            actionType = segObj.optString("actionType", "skip"),
                            startSeconds = start,
                            endSeconds = end
                        )
                    )
                }
            }
        }
        return emptyList()
    }

    fun findSkipTarget(
        segments: List<SponsorSegment>,
        currentTimeSeconds: Double,
        alreadySkippedUuids: Set<String>
    ): SponsorSegment? {
        return segments.firstOrNull { seg ->
            seg.actionType == "skip" &&
                !alreadySkippedUuids.contains(seg.uuid) &&
                seg.containsTime(currentTimeSeconds)
        }
    }
}
