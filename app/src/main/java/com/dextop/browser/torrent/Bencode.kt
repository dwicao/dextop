package com.dextop.browser.torrent

/**
 * Minimal bencode parser/encoder for BitTorrent metainfo and peer messages.
 * Parsed values: Long (integers), ByteArray (byte strings), List<Any>,
 * LinkedHashMap<String, Any> (dictionaries, keys decoded as UTF-8).
 */
object Bencode {

    fun parse(data: ByteArray): Any {
        val parser = Parser(data)
        val value = parser.parseValue(depth = 0)
        require(parser.pos == data.size) { "Trailing bytes after bencoded value" }
        return value
    }

    /**
     * Parses one value starting at [offset] without requiring end-of-input.
     * Returns the value and the absolute offset just past it (used for
     * BEP9 metadata messages: bencoded header dict + raw data payload).
     */
    fun parsePrefix(data: ByteArray, offset: Int = 0): Pair<Any, Int> {
        val parser = Parser(data, offset)
        val value = parser.parseValue(depth = 0)
        return value to parser.pos
    }

    fun encode(value: Any): ByteArray {
        val out = java.io.ByteArrayOutputStream()
        encodeInto(value, out)
        return out.toByteArray()
    }

    private fun encodeInto(value: Any, out: java.io.ByteArrayOutputStream) {
        when (value) {
            is Long -> {
                out.write('i'.code)
                out.write(value.toString().toByteArray(Charsets.US_ASCII))
                out.write('e'.code)
            }
            is Int -> encodeInto(value.toLong(), out)
            is ByteArray -> {
                out.write(value.size.toString().toByteArray(Charsets.US_ASCII))
                out.write(':'.code)
                out.write(value)
            }
            is String -> encodeInto(value.toByteArray(Charsets.UTF_8), out)
            is List<*> -> {
                out.write('l'.code)
                value.forEach { encodeInto(it ?: ByteArray(0), out) }
                out.write('e'.code)
            }
            is Map<*, *> -> {
                out.write('d'.code)
                val entries = value.entries.map { (key, v) ->
                    (key as String).toByteArray(Charsets.UTF_8) to v
                }.sortedWith { a, b -> compareBytes(a.first, b.first) }
                for ((keyBytes, v) in entries) {
                    encodeInto(keyBytes, out)
                    encodeInto(v ?: ByteArray(0), out)
                }
                out.write('e'.code)
            }
            else -> throw IllegalArgumentException("Unencodable bencode value: ${value.javaClass}")
        }
    }

    internal fun compareBytes(a: ByteArray, b: ByteArray): Int {
        val len = minOf(a.size, b.size)
        for (i in 0 until len) {
            val diff = (a[i].toInt() and 0xFF) - (b[i].toInt() and 0xFF)
            if (diff != 0) return diff
        }
        return a.size - b.size
    }

    private class Parser(private val data: ByteArray, startPos: Int = 0) {
        var pos = startPos
            private set

        fun parseValue(depth: Int): Any {
            require(depth <= 100) { "Bencode nesting too deep" }
            require(pos < data.size) { "Unexpected end of bencoded data" }
            return when (data[pos].toInt().toChar()) {
                'i' -> parseInteger()
                'l' -> parseList(depth)
                'd' -> parseDict(depth)
                in '0'..'9' -> parseString()
                else -> throw IllegalArgumentException("Invalid bencode prefix at $pos")
            }
        }

        private fun parseInteger(): Long {
            pos++ // consume 'i'
            val end = indexOfEnd()
            val text = String(data, pos, end - pos, Charsets.US_ASCII)
            pos = end + 1
            return text.toLongOrNull()
                ?: throw IllegalArgumentException("Invalid bencode integer: $text")
        }

        private fun parseString(): ByteArray {
            val colon = indexOfColon()
            val length = String(data, pos, colon - pos, Charsets.US_ASCII).toIntOrNull()
                ?: throw IllegalArgumentException("Invalid bencode string length")
            require(length >= 0) { "Negative bencode string length" }
            val start = colon + 1
            require(start + length <= data.size) { "Bencode string overruns input" }
            pos = start + length
            return data.copyOfRange(start, start + length)
        }

        private fun parseList(depth: Int): List<Any> {
            pos++ // consume 'l'
            val out = ArrayList<Any>()
            while (true) {
                require(pos < data.size) { "Unterminated bencode list" }
                if (data[pos].toInt().toChar() == 'e') {
                    pos++
                    return out
                }
                out.add(parseValue(depth + 1))
            }
        }

        private fun parseDict(depth: Int): LinkedHashMap<String, Any> {
            pos++ // consume 'd'
            val out = LinkedHashMap<String, Any>()
            while (true) {
                require(pos < data.size) { "Unterminated bencode dict" }
                if (data[pos].toInt().toChar() == 'e') {
                    pos++
                    return out
                }
                val key = String(parseString(), Charsets.UTF_8)
                out[key] = parseValue(depth + 1)
            }
        }

        private fun indexOfEnd(): Int {
            var i = pos
            while (i < data.size && data[i].toInt().toChar() != 'e') i++
            require(i < data.size) { "Unterminated bencode integer" }
            return i
        }

        private fun indexOfColon(): Int {
            var i = pos
            while (i < data.size && data[i].toInt().toChar() != ':') i++
            require(i < data.size) { "Missing ':' in bencode string" }
            return i
        }
    }
}

/** Convenience accessors over parsed bencode dictionaries. */
@Suppress("UNCHECKED_CAST")
internal fun Any?.asBencodeMap(): Map<String, Any>? = this as? Map<String, Any>

internal fun Map<String, Any>?.bString(key: String): ByteArray? = this?.get(key) as? ByteArray

internal fun Map<String, Any>?.bLong(key: String): Long? = (this?.get(key) as? Number)?.toLong()

internal fun Map<String, Any>?.bMap(key: String): Map<String, Any>? = this?.get(key).asBencodeMap()

internal fun Map<String, Any>?.bList(key: String): List<*>? = this?.get(key) as? List<*>

internal fun ByteArray?.utf8OrNull(): String? =
    this?.let { String(it, Charsets.UTF_8).takeIf { s -> s.isNotBlank() } }

internal fun sha1(data: ByteArray): ByteArray =
    java.security.MessageDigest.getInstance("SHA-1").digest(data)

internal fun ByteArray.toHex(): String {
    val sb = StringBuilder(size * 2)
    for (b in this) sb.append("%02x".format(b.toInt() and 0xFF))
    return sb.toString()
}

internal fun hexToBytes(hex: String): ByteArray? {
    val clean = hex.trim().lowercase()
    if (clean.length % 2 != 0 || clean.any { it !in '0'..'9' && it !in 'a'..'f' }) return null
    val out = ByteArray(clean.length / 2)
    for (i in out.indices) {
        val hi = Character.digit(clean[i * 2], 16)
        val lo = Character.digit(clean[i * 2 + 1], 16)
        if (hi < 0 || lo < 0) return null
        out[i] = ((hi shl 4) or lo).toByte()
    }
    return out
}
