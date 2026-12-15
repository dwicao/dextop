package com.dextop.browser.torrent

import java.net.URLDecoder

/** Parsed magnet link (BitTorrent v1 / btih only in Phase 1). */
data class MagnetLink(
    val infoHash: ByteArray,
    val displayName: String?,
    val trackers: List<String>,
    val rawUri: String
) {
    val infoHashHex: String get() = infoHash.toHex()

    override fun equals(other: Any?): Boolean =
        other is MagnetLink && infoHash.contentEquals(other.infoHash)

    override fun hashCode(): Int = infoHash.contentHashCode()

    companion object {
        fun isMagnetUri(raw: String?): Boolean =
            raw?.trim()?.startsWith("magnet:", ignoreCase = true) == true

        fun parse(rawUri: String): MagnetLink {
            val trimmed = rawUri.trim()
            require(isMagnetUri(trimmed)) { "Not a magnet link" }
            val query = trimmed.substringAfter('?', "")
            var infoHash: ByteArray? = null
            var displayName: String? = null
            val trackers = ArrayList<String>()
            for (pair in query.split('&')) {
                if (pair.isEmpty()) continue
                val key = pair.substringBefore('=').lowercase()
                val value = urlDecode(pair.substringAfter('=', ""))
                when (key) {
                    "xt" -> {
                        val xt = value.trim()
                        if (xt.startsWith("urn:btih:", ignoreCase = true)) {
                            infoHash = parseBtih(xt.substring(9))
                        }
                    }
                    "dn" -> displayName = value.takeIf { it.isNotBlank() }
                    "tr" -> value.takeIf { it.isNotBlank() }?.let { trackers.add(it) }
                }
            }
            val hash = infoHash
                ?: throw IllegalArgumentException("Magnet link has no BitTorrent v1 infohash")
            return MagnetLink(
                infoHash = hash,
                displayName = displayName,
                trackers = trackers.distinct(),
                rawUri = trimmed
            )
        }

        /** btih payload: 40-char hex or 32-char base32 (RFC 4648, no padding). */
        internal fun parseBtih(payload: String): ByteArray? {
            val clean = payload.trim()
            if (clean.length == 40) return hexToBytes(clean)
            if (clean.length != 32) return null
            // Base32 decode (alphabet A-Z2-7, case-insensitive).
            val out = ByteArray(20)
            var buffer = 0
            var bitsLeft = 0
            var outPos = 0
            for (ch in clean.uppercase()) {
                val value = when (ch) {
                    in 'A'..'Z' -> ch - 'A'
                    in '2'..'7' -> ch - '2' + 26
                    else -> return null
                }
                buffer = (buffer shl 5) or value
                bitsLeft += 5
                if (bitsLeft >= 8) {
                    bitsLeft -= 8
                    if (outPos < out.size) {
                        out[outPos++] = ((buffer shr bitsLeft) and 0xFF).toByte()
                    }
                }
            }
            return if (outPos == 20) out else null
        }

        private fun urlDecode(value: String): String =
            runCatching { URLDecoder.decode(value, Charsets.UTF_8.name()) }.getOrDefault(value)
    }
}
