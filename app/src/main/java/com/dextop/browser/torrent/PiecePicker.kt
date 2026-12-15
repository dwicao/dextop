package com.dextop.browser.torrent

/**
 * Rarest-first piece selection with endgame support.
 *
 * Thread-safety: all state-changing/query methods are synchronized; a
 * typical engine has one picker per torrent shared by all peer threads.
 */
class PiecePicker(
    val pieceCount: Int,
    wantedPieces: BooleanArray
) {
    init {
        require(wantedPieces.size == pieceCount) { "Wanted bitmap size mismatch" }
    }

    private var wanted: BooleanArray = wantedPieces.copyOf()
    private val completed = BooleanArray(pieceCount)
    private val availability = IntArray(pieceCount)
    private val inFlight = IntArray(pieceCount)

    var completedWantedCount: Int = 0
        private set

    val wantedCount: Int get() = wanted.count { it }

    fun isWanted(piece: Int): Boolean = wanted[piece]

    fun isComplete(piece: Int): Boolean = completed[piece]

    fun allWantedComplete(): Boolean = completedWantedCount >= wantedCount

    /**
     * Replaces the wanted set (file selection changed). Completed pieces
     * that are no longer wanted simply stop counting toward completion.
     */
    @Synchronized
    fun setWantedPieces(newWanted: BooleanArray) {
        require(newWanted.size == pieceCount) { "Wanted bitmap size mismatch" }
        wanted = newWanted.copyOf()
        completedWantedCount = (0 until pieceCount).count { completed[it] && wanted[it] }
    }

    /** Marks a piece verified-complete (also used when restoring resume state). */
    @Synchronized
    fun markCompleted(piece: Int) {
        if (piece in 0 until pieceCount && !completed[piece]) {
            completed[piece] = true
            if (wanted[piece]) completedWantedCount++
        }
        inFlight[piece] = 0
    }

    @Synchronized
    fun onPeerBitfield(bitfield: BooleanArray) {
        val n = minOf(bitfield.size, pieceCount)
        for (i in 0 until n) {
            if (bitfield[i]) availability[i]++
        }
    }

    @Synchronized
    fun onHave(piece: Int) {
        if (piece in 0 until pieceCount) availability[piece]++
    }

    @Synchronized
    fun onPeerPiecesGone(pieces: Set<Int>) {
        for (piece in pieces) {
            if (piece in 0 until pieceCount && availability[piece] > 0) availability[piece]--
        }
    }

    @Synchronized
    fun onPeerGone(bitfield: BooleanArray?) {
        if (bitfield != null) {
            val n = minOf(bitfield.size, pieceCount)
            for (i in 0 until n) {
                if (bitfield[i] && availability[i] > 0) availability[i]--
            }
        }
    }

    @Synchronized
    fun acquireInFlight(piece: Int) {
        if (piece in 0 until pieceCount) inFlight[piece]++
    }

    @Synchronized
    fun releaseInFlight(piece: Int) {
        if (piece in 0 until pieceCount && inFlight[piece] > 0) inFlight[piece]--
    }

    @Synchronized
    fun clearInFlight(piece: Int) {
        if (piece in 0 until pieceCount) inFlight[piece] = 0
    }

    /** Set-based variant of [pick] used by the peer wire protocol. */
    @Synchronized
    fun pick(havePieces: Set<Int>): Int? {
        var bestFresh = -1
        var bestFreshAvailability = Int.MAX_VALUE
        var bestAny = -1
        var bestAnyAvailability = Int.MAX_VALUE
        for (i in 0 until pieceCount) {
            if (i !in havePieces || !wanted[i] || completed[i]) continue
            val avail = availability[i]
            if (avail < bestAnyAvailability) {
                bestAnyAvailability = avail
                bestAny = i
            }
            if (inFlight[i] == 0 && avail < bestFreshAvailability) {
                bestFreshAvailability = avail
                bestFresh = i
            }
        }
        return when {
            bestFresh >= 0 -> bestFresh
            bestAny >= 0 -> bestAny
            else -> null
        }
    }

    /**
     * Picks the next piece for a peer holding [peerHas]: rarest available
     * wanted piece first; pieces already in-flight elsewhere are only
     * duplicated in endgame (when nothing else is available).
     */
    @Synchronized
    fun pick(peerHas: BooleanArray): Int? {
        var bestFresh = -1
        var bestFreshAvailability = Int.MAX_VALUE
        var bestAny = -1
        var bestAnyAvailability = Int.MAX_VALUE
        val n = minOf(peerHas.size, pieceCount)
        for (i in 0 until n) {
            if (!peerHas[i] || !wanted[i] || completed[i]) continue
            val avail = availability[i]
            if (avail < bestAnyAvailability) {
                bestAnyAvailability = avail
                bestAny = i
            }
            if (inFlight[i] == 0 && avail < bestFreshAvailability) {
                bestFreshAvailability = avail
                bestFresh = i
            }
        }
        return when {
            bestFresh >= 0 -> bestFresh
            bestAny >= 0 -> bestAny // endgame duplicate
            else -> null
        }
    }

    /** Snapshot of completed flags (for resume persistence). */
    @Synchronized
    fun completedSnapshot(): BooleanArray = completed.copyOf()

    companion object {
        /** Wanted-piece bitmap for the given wanted file indices. */
        fun wantedPiecesForFiles(metainfo: TorrentMetainfo, wantedFiles: Set<Int>): BooleanArray {
            val wanted = BooleanArray(metainfo.pieceCount)
            for (fileIndex in wantedFiles) {
                if (fileIndex !in metainfo.files.indices) continue
                val range = metainfo.filePieceRange(fileIndex)
                for (piece in range) {
                    if (piece in wanted.indices) wanted[piece] = true
                }
            }
            return wanted
        }
    }
}

/** Tiny synchronized rate limiter shared by all peers of one torrent session. */
class RateLimiter(@Volatile var bytesPerSecond: Long) {
    private var nextFreeNanos = 0L

    /** Blocks until [byteCount] may be transferred at the configured rate. */
    fun acquire(byteCount: Int) {
        val rate = bytesPerSecond
        if (rate <= 0L || byteCount <= 0) return
        val waitNanos: Long
        synchronized(this) {
            val now = System.nanoTime()
            val start = maxOf(now, nextFreeNanos)
            val duration = (byteCount.toDouble() * 1_000_000_000.0 / rate.toDouble()).toLong()
            nextFreeNanos = start + duration
            waitNanos = (start - now).coerceAtLeast(0L)
            // Prevent unbounded credit accumulation while idle.
            if (nextFreeNanos < now - 1_000_000_000L) nextFreeNanos = now
        }
        if (waitNanos > 0L) {
            try {
                Thread.sleep(waitNanos / 1_000_000L, (waitNanos % 1_000_000L).toInt())
            } catch (e: InterruptedException) {
                Thread.currentThread().interrupt()
            }
        }
    }
}
