package com.dextop.browser.torrent

/** One file inside a torrent (path segments relative to the torrent root). */
data class TorrentFileEntry(
    val path: List<String>,
    val length: Long,
    /** Cumulative offset of this file's first byte within the torrent data. */
    val offset: Long
) {
    val displayPath: String get() = path.joinToString("/")
}

/**
 * Parsed torrent metainfo (from a `.torrent` file or from BEP9 metadata
 * fetched for a magnet link). [infoDict] is retained so the metainfo can be
 * re-encoded/persisted; its canonical encoding hashes to [infoHash].
 */
class TorrentMetainfo(
    val infoHash: ByteArray,
    val name: String,
    val pieceLength: Long,
    val pieceHashes: List<ByteArray>,
    val files: List<TorrentFileEntry>,
    val announce: String?,
    val announceList: List<List<String>>,
    val infoDict: Map<String, Any>
) {
    val totalLength: Long = files.sumOf { it.length }
    val pieceCount: Int get() = pieceHashes.size

    /** All trackers flattened, de-duplicated, announce first. */
    val trackers: List<String> = buildList {
        announce?.takeIf { it.isNotBlank() }?.let { add(it) }
        for (tier in announceList) {
            for (tracker in tier) {
                if (tracker.isNotBlank() && tracker !in this) add(tracker)
            }
        }
    }

    fun pieceByteCount(pieceIndex: Int): Long {
        val start = pieceIndex.toLong() * pieceLength
        return minOf(pieceLength, totalLength - start).coerceAtLeast(0L)
    }

    /** First/last piece indices covering file [fileIndex] (empty file -> -1..-2). */
    fun filePieceRange(fileIndex: Int): IntRange {
        val file = files[fileIndex]
        if (file.length <= 0L) return -1..-2
        val first = (file.offset / pieceLength).toInt()
        val last = ((file.offset + file.length - 1L) / pieceLength).toInt()
        return first..last
    }

    /** Full metainfo dict (info + trackers) re-encoded for persistence. */
    fun encodeMetainfoBytes(): ByteArray {
        val top = mutableMapOf<String, Any>("info" to infoDict)
        announce?.let { top["announce"] = it }
        if (announceList.isNotEmpty()) {
            top["announce-list"] = announceList.map { tier ->
                tier.map { it.toByteArray(Charsets.UTF_8) }
            }
        }
        return Bencode.encode(top)
    }

    override fun equals(other: Any?): Boolean =
        other is TorrentMetainfo && infoHash.contentEquals(other.infoHash) && name == other.name

    override fun hashCode(): Int = infoHash.contentHashCode()

    companion object {
        const val MAX_PIECE_LENGTH = 64L * 1024 * 1024
        const val MAX_PIECES = 250_000

        fun parse(bytes: ByteArray): TorrentMetainfo {
            val top = Bencode.parse(bytes).asBencodeMap()
                ?: throw IllegalArgumentException("Torrent file is not a bencoded dictionary")
            val info = top.bMap("info")
                ?: throw IllegalArgumentException("Torrent file has no info dictionary")
            val infoHash = sha1(Bencode.encode(info))
            val announce = top.bString("announce").utf8OrNull()
            val announceList = parseAnnounceList(top.bList("announce-list"))
            return fromInfoDict(info, infoHash, announce, announceList)
        }

        /** Builds metainfo from an info dict (e.g. fetched via BEP9 for magnet links). */
        fun fromInfoDict(
            info: Map<String, Any>,
            infoHash: ByteArray,
            announce: String?,
            announceList: List<List<String>>
        ): TorrentMetainfo {
            require(infoHash.size == 20) { "Invalid infohash length" }
            val name = (info.bString("name.utf-8") ?: info.bString("name")).utf8OrNull()
                ?: throw IllegalArgumentException("Torrent has no name")
            val pieceLength = info.bLong("piece length")
                ?: throw IllegalArgumentException("Torrent has no piece length")
            require(pieceLength in 1..MAX_PIECE_LENGTH) {
                "Unsupported piece length: $pieceLength"
            }
            val piecesRaw = info.bString("pieces")
                ?: throw IllegalArgumentException("Torrent has no pieces")
            require(piecesRaw.size % 20 == 0) { "Corrupt pieces hash data" }
            val hashes = (piecesRaw.indices step 20).map { start ->
                piecesRaw.copyOfRange(start, minOf(start + 20, piecesRaw.size))
            }
            require(hashes.isNotEmpty() && hashes.size <= MAX_PIECES) {
                "Unsupported piece count: ${hashes.size}"
            }

            val files = ArrayList<TorrentFileEntry>()
            var offset = 0L
            val fileList = info.bList("files")
            if (fileList != null) {
                for (entry in fileList) {
                    val fileMap = entry.asBencodeMap()
                        ?: throw IllegalArgumentException("Corrupt file entry in torrent")
                    val length = fileMap.bLong("length")
                        ?: throw IllegalArgumentException("Torrent file has no length")
                    require(length >= 0L) { "Negative torrent file length" }
                    val pathSegments = fileMap.bList("path")?.mapNotNull { segment ->
                        (segment as? ByteArray)?.utf8OrNull()
                    }?.filter { it.isNotBlank() && it != "." && it != ".." }
                    require(!pathSegments.isNullOrEmpty()) { "Torrent file has empty path" }
                    files.add(TorrentFileEntry(pathSegments, length, offset))
                    offset += length
                }
            } else {
                val length = info.bLong("length")
                    ?: throw IllegalArgumentException("Torrent has no file length")
                require(length >= 0L) { "Negative torrent file length" }
                files.add(TorrentFileEntry(listOf(name), length, 0L))
                offset = length
            }
            require(files.isNotEmpty()) { "Torrent contains no files" }
            val expectedPieces = if (offset == 0L) 1L else (offset + pieceLength - 1) / pieceLength
            require(expectedPieces == hashes.size.toLong()) {
                "Piece hash count mismatch (metainfo corrupt or truncated)"
            }
            return TorrentMetainfo(
                infoHash = infoHash.copyOf(),
                name = sanitizeSegment(name),
                pieceLength = pieceLength,
                pieceHashes = hashes,
                files = files,
                announce = announce?.takeIf { it.isNotBlank() },
                announceList = announceList,
                infoDict = info
            )
        }

        private fun parseAnnounceList(raw: List<*>?): List<List<String>> {
            if (raw == null) return emptyList()
            return raw.mapNotNull { tier ->
                (tier as? List<*>)?.mapNotNull { tracker ->
                    (tracker as? ByteArray)?.utf8OrNull()
                }?.filter { it.isNotBlank() }
            }.filter { it.isNotEmpty() }
        }

        internal fun sanitizeSegment(raw: String): String {
            val cleaned = raw.replace(Regex("[\\\\/:*?\"<>|\\u0000-\\u001F]"), "_").trim()
            return cleaned.ifBlank { "torrent" }
        }
    }
}
