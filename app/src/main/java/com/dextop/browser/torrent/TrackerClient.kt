package com.dextop.browser.torrent

import java.net.DatagramPacket
import java.net.DatagramSocket
import java.net.HttpURLConnection
import java.net.InetAddress
import java.net.InetSocketAddress
import java.net.URI
import java.net.URL
import java.nio.ByteBuffer
import java.nio.ByteOrder

data class AnnounceResult(
    val peers: List<InetSocketAddress>,
    val intervalSec: Int,
    val warning: String? = null
)

/**
 * BitTorrent tracker client: HTTP announce (BEP 3) and UDP announce (BEP 15).
 * IPv6 compact peer results are ignored in Phase 1.
 */
object TrackerClient {

    const val EVENT_NONE = 0
    const val EVENT_COMPLETED = 1
    const val EVENT_STARTED = 2
    const val EVENT_STOPPED = 3

    private const val UDP_CONNECT_MAGIC = 0x41727101980L

    fun announce(
        trackerUrl: String,
        infoHash: ByteArray,
        peerId: ByteArray,
        listenPort: Int,
        uploaded: Long,
        downloaded: Long,
        left: Long,
        event: Int,
        timeoutMs: Int = 15_000
    ): AnnounceResult {
        val url = trackerUrl.trim()
        return if (url.startsWith("udp:", ignoreCase = true)) {
            announceUdp(url, infoHash, peerId, listenPort, uploaded, downloaded, left, event, timeoutMs)
        } else {
            announceHttp(url, infoHash, peerId, listenPort, uploaded, downloaded, left, event, timeoutMs)
        }
    }

    fun announceHttp(
        trackerUrl: String,
        infoHash: ByteArray,
        peerId: ByteArray,
        listenPort: Int,
        uploaded: Long,
        downloaded: Long,
        left: Long,
        event: Int,
        timeoutMs: Int
    ): AnnounceResult {
        val query = buildString {
            append("?info_hash=").append(percentEncodeBytes(infoHash))
            append("&peer_id=").append(percentEncodeBytes(peerId))
            append("&port=").append(listenPort)
            append("&uploaded=").append(uploaded)
            append("&downloaded=").append(downloaded)
            append("&left=").append(left)
            append("&compact=1")
            if (event != EVENT_NONE) {
                append("&event=").append(
                    when (event) {
                        EVENT_COMPLETED -> "completed"
                        EVENT_STARTED -> "started"
                        EVENT_STOPPED -> "stopped"
                        else -> "none"
                    }
                )
            }
        }
        val connection = (URL(trackerUrl + query).openConnection() as HttpURLConnection).apply {
            connectTimeout = timeoutMs
            readTimeout = timeoutMs
            requestMethod = "GET"
            setRequestProperty("User-Agent", "DextopTorrent/1.0")
        }
        try {
            val body = connection.inputStream.use { it.readBytes() }
            val dict = Bencode.parse(body).asBencodeMap()
                ?: throw IllegalArgumentException("Invalid tracker response")
            val failure = dict.bString("failure reason")?.utf8OrNull()
            if (!failure.isNullOrBlank()) throw IllegalStateException(failure)
            val peersRaw = dict.bString("peers")
            val interval = (dict.bLong("interval") ?: 1800L).toInt().coerceIn(30, 86_400)
            return AnnounceResult(parseCompactPeers(peersRaw), interval, dict.bString("warning message").utf8OrNull())
        } finally {
            connection.disconnect()
        }
    }

    fun announceUdp(
        trackerUrl: String,
        infoHash: ByteArray,
        peerId: ByteArray,
        listenPort: Int,
        uploaded: Long,
        downloaded: Long,
        left: Long,
        event: Int,
        timeoutMs: Int
    ): AnnounceResult {
        val parsed = URI(trackerUrl)
        val host = parsed.host ?: throw IllegalArgumentException("Invalid UDP tracker URL: $trackerUrl")
        val port = parsed.port.takeIf { it > 0 } ?: 6969
        val address = InetAddress.getByName(host)
        DatagramSocket().use { socket ->
            socket.soTimeout = timeoutMs
            val transactionId = (Math.random() * Int.MAX_VALUE).toInt()
            val connectRequest = buildUdpConnectRequest(transactionId)
            socket.send(DatagramPacket(connectRequest, connectRequest.size, address, port))
            val connectBuffer = ByteArray(16)
            val connectPacket = DatagramPacket(connectBuffer, connectBuffer.size)
            socket.receive(connectPacket)
            val connectionId = parseUdpConnectResponse(
                connectBuffer.copyOf(connectPacket.length), transactionId
            )
            val key = (Math.random() * Int.MAX_VALUE).toInt()
            val announceRequest = buildUdpAnnounceRequest(
                connectionId = connectionId,
                transactionId = transactionId,
                infoHash = infoHash,
                peerId = peerId,
                downloaded = downloaded,
                left = left,
                uploaded = uploaded,
                event = event,
                ip = 0,
                key = key,
                listenPort = listenPort
            )
            socket.send(DatagramPacket(announceRequest, announceRequest.size, address, port))
            val responseBuffer = ByteArray(64 * 1024)
            val responsePacket = DatagramPacket(responseBuffer, responseBuffer.size)
            socket.receive(responsePacket)
            return parseUdpAnnounceResponse(
                responseBuffer.copyOf(responsePacket.length), transactionId
            )
        }
    }

    internal fun buildUdpConnectRequest(transactionId: Int): ByteArray {
        val buffer = ByteBuffer.allocate(16).order(ByteOrder.BIG_ENDIAN)
        buffer.putLong(UDP_CONNECT_MAGIC)
        buffer.putInt(0) // connect action
        buffer.putInt(transactionId)
        return buffer.array()
    }

    internal fun parseUdpConnectResponse(data: ByteArray, expectedTransactionId: Int): Long {
        require(data.size >= 16) { "Short UDP connect response" }
        val buffer = ByteBuffer.wrap(data).order(ByteOrder.BIG_ENDIAN)
        val action = buffer.int
        val transactionId = buffer.int
        require(action == 0 && transactionId == expectedTransactionId) { "UDP connect mismatch" }
        return buffer.long
    }

    internal fun buildUdpAnnounceRequest(
        connectionId: Long,
        transactionId: Int,
        infoHash: ByteArray,
        peerId: ByteArray,
        downloaded: Long,
        left: Long,
        uploaded: Long,
        event: Int,
        ip: Int,
        key: Int,
        listenPort: Int
    ): ByteArray {
        require(infoHash.size == 20) { "infohash must be 20 bytes" }
        require(peerId.size == 20) { "peer id must be 20 bytes" }
        val buffer = ByteBuffer.allocate(98).order(ByteOrder.BIG_ENDIAN)
        buffer.putLong(connectionId)
        buffer.putInt(1) // announce action
        buffer.putInt(transactionId)
        buffer.put(infoHash)
        buffer.put(peerId)
        buffer.putLong(downloaded)
        buffer.putLong(left)
        buffer.putLong(uploaded)
        buffer.putInt(event)
        buffer.putInt(ip)
        buffer.putInt(key)
        buffer.putInt(-1) // num_want: default
        buffer.putShort(listenPort.toShort())
        return buffer.array()
    }

    internal fun parseUdpAnnounceResponse(data: ByteArray, expectedTransactionId: Int): AnnounceResult {
        require(data.size >= 20) { "Short UDP announce response" }
        val buffer = ByteBuffer.wrap(data).order(ByteOrder.BIG_ENDIAN)
        val action = buffer.int
        val transactionId = buffer.int
        require(action == 1 && transactionId == expectedTransactionId) { "UDP announce mismatch" }
        val interval = buffer.int.coerceIn(30, 86_400)
        buffer.int // leechers
        buffer.int // seeders
        val peers = ArrayList<InetSocketAddress>()
        while (buffer.remaining() >= 6) {
            val ipBytes = ByteArray(4)
            buffer.get(ipBytes)
            val peerPort = buffer.short.toInt() and 0xFFFF
            if (peerPort > 0) {
                peers.add(InetSocketAddress(InetAddress.getByAddress(ipBytes), peerPort))
            }
        }
        return AnnounceResult(peers, interval)
    }

    internal fun parseCompactPeers(raw: ByteArray?): List<InetSocketAddress> {
        if (raw == null || raw.size < 6) return emptyList()
        val out = ArrayList<InetSocketAddress>()
        var offset = 0
        while (offset + 6 <= raw.size) {
            val ipBytes = raw.copyOfRange(offset, offset + 4)
            val peerPort = ((raw[offset + 4].toInt() and 0xFF) shl 8) or (raw[offset + 5].toInt() and 0xFF)
            if (peerPort > 0) {
                runCatching { out.add(InetSocketAddress(InetAddress.getByAddress(ipBytes), peerPort)) }
            }
            offset += 6
        }
        return out
    }

    private fun percentEncodeBytes(data: ByteArray): String {
        val sb = StringBuilder(data.size * 3)
        for (b in data) {
            val v = b.toInt() and 0xFF
            val ch = v.toChar()
            if (ch in 'A'..'Z' || ch in 'a'..'z' || ch in '0'..'9' ||
                ch == '-' || ch == '.' || ch == '_' || ch == '~'
            ) {
                sb.append(ch)
            } else {
                sb.append('%').append("%02X".format(v))
            }
        }
        return sb.toString()
    }
}
