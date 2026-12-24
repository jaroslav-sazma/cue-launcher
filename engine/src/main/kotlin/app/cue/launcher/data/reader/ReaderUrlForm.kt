package app.cue.launcher.data.reader

// Contract: the canonical form OkHttp's HttpUrl gives an https address the rule took — the path's dot
// segments resolved and an empty one made "/", the path and query percent-encoded as HttpUrl encodes
// them, an IPv6 literal compressed, a mapped IPv4 one unbracketed — written without OkHttp, which
// :engine does not have. ReaderUrlsTest in :app holds the two equal.
@Suppress("TooManyFunctions")
internal object ReaderUrlForm {

    // What follows the authority: empty, or starting with '/', '?' or '#'. Whitespace, controls and
    // a backslash were refused before.
    fun tail(tail: String): String {
        val pathEnd = tail.indexOfFirst { it == '?' || it == '#' }.takeIf { it >= 0 } ?: tail.length
        val out = StringBuilder(tail.length + 1)
        path(tail.substring(0, pathEnd), out)
        var rest = tail.substring(pathEnd)
        if (rest.startsWith('?')) {
            val queryEnd = rest.indexOf('#').takeIf { it >= 0 } ?: rest.length
            out.append('?')
            encode(rest.substring(1, queryEnd), QUERY_ENCODED, out)
            rest = rest.substring(queryEnd)
        }
        // A fragment keeps Unicode, and the controls HttpUrl would encode in it are refused already.
        out.append(rest)
        return out.toString()
    }

    private fun path(path: String, out: StringBuilder) {
        val segments = mutableListOf("")
        var i = 1
        while (i < path.length) {
            val slash = path.indexOf('/', i).takeIf { it >= 0 } ?: path.length
            val trailing = slash < path.length
            val segment = StringBuilder().also { encode(path.substring(i, slash), PATH_ENCODED, it) }.toString()
            push(segments, segment, trailing)
            i = if (trailing) slash + 1 else slash
        }
        segments.forEach { out.append('/').append(it) }
    }

    private fun push(segments: MutableList<String>, segment: String, trailing: Boolean) {
        when {
            segment == "." || segment.equals("%2e", ignoreCase = true) -> return
            DOT_DOT.any { it.equals(segment, ignoreCase = true) } -> {
                pop(segments)
                return
            }
            segments.last().isEmpty() -> segments[segments.lastIndex] = segment
            else -> segments += segment
        }
        if (trailing) segments += ""
    }

    private fun pop(segments: MutableList<String>) {
        val removed = segments.removeAt(segments.lastIndex)
        if (removed.isEmpty() && segments.isNotEmpty()) segments[segments.lastIndex] = "" else segments += ""
    }

    // A '%' stays as it is, encoded or not, as HttpUrl leaves an address that is already encoded.
    private fun encode(text: String, encoded: String, out: StringBuilder) {
        var i = 0
        while (i < text.length) {
            val codePoint = text.codePointAt(i)
            val count = Character.charCount(codePoint)
            if (codePoint >= DELETE || codePoint.toChar() in encoded) {
                text.substring(i, i + count).toByteArray(Charsets.UTF_8).forEach { byte ->
                    val b = byte.toInt() and BYTE_MASK
                    out.append('%').append(HEX[b shr NIBBLE]).append(HEX[b and NIBBLE_MASK])
                }
            } else {
                out.appendCodePoint(codePoint)
            }
            i += count
        }
    }

    fun bracketedHost(host: String): String? {
        val inner = host.removePrefix("[").removeSuffix("]")
        val address = if (':' in inner) decodeIpv6(inner) else null
        return address?.let { if (isMappedIpv4(it)) ipv4Text(it) else "[${ipv6Text(it)}]" }
    }

    private fun isMappedIpv4(address: ByteArray): Boolean =
        (0 until MAPPED_PREFIX).all { address[it] == 0.toByte() } &&
            address[MAPPED_PREFIX] == FF && address[MAPPED_PREFIX + 1] == FF

    private fun ipv4Text(address: ByteArray): String =
        (IPV4_START until IPV6_BYTES).joinToString(".") { (address[it].toInt() and BYTE_MASK).toString() }

    @Suppress("CyclomaticComplexMethod", "LoopWithTooManyJumpStatements", "NestedBlockDepth", "ReturnCount")
    private fun decodeIpv6(input: String): ByteArray? {
        val address = ByteArray(IPV6_BYTES)
        var b = 0
        var compress = -1
        var groupOffset = -1
        var i = 0
        while (i < input.length) {
            if (b == address.size) return null
            if (input.startsWith("::", i)) {
                if (compress != -1) return null
                i += 2
                b += 2
                compress = b
                if (i == input.length) break
            } else if (b != 0) {
                when {
                    input.startsWith(":", i) -> i++
                    input.startsWith(".", i) -> {
                        if (!decodeIpv4(input, groupOffset, address, b - 2)) return null
                        b += 2
                        break
                    }
                    else -> return null
                }
            }
            var value = 0
            groupOffset = i
            while (i < input.length) {
                val digit = Character.digit(input[i], HEX_RADIX)
                if (digit == -1) break
                value = (value shl NIBBLE) + digit
                i++
            }
            val length = i - groupOffset
            if (length == 0 || length > MAX_GROUP_DIGITS) return null
            address[b++] = (value ushr Byte.SIZE_BITS and BYTE_MASK).toByte()
            address[b++] = (value and BYTE_MASK).toByte()
        }
        if (b != address.size) {
            if (compress == -1) return null
            address.copyInto(address, address.size - (b - compress), compress, b)
            address.fill(0, compress, compress + (address.size - b))
        }
        return address
    }

    @Suppress("ReturnCount")
    private fun decodeIpv4(input: String, start: Int, address: ByteArray, offset: Int): Boolean {
        var b = offset
        var i = start
        while (i < input.length) {
            if (b == address.size) return false
            if (b != offset) {
                if (input[i] != '.') return false
                i++
            }
            var value = 0
            val groupStart = i
            while (i < input.length && input[i] in '0'..'9') {
                if (value == 0 && groupStart != i) return false
                value = value * DECIMAL + (input[i] - '0')
                if (value > BYTE_MASK) return false
                i++
            }
            if (i == groupStart) return false
            address[b++] = value.toByte()
        }
        return b == offset + IPV4_BYTES
    }

    // The longest run of two or more zero groups becomes "::", the first of equal runs.
    private fun ipv6Text(address: ByteArray): String {
        var runStart = -1
        var runLength = 0
        var i = 0
        while (i < address.size) {
            val start = i
            while (i < address.size && address[i].toInt() == 0 && address[i + 1].toInt() == 0) i += 2
            val length = i - start
            if (length > runLength && length >= MIN_RUN_BYTES) {
                runStart = start
                runLength = length
            }
            i += 2
        }
        val out = StringBuilder()
        i = 0
        while (i < address.size) {
            if (i == runStart) {
                out.append(':')
                i += runLength
                if (i == address.size) out.append(':')
            } else {
                if (i > 0) out.append(':')
                val high = address[i].toInt() and BYTE_MASK
                val group = (high shl Byte.SIZE_BITS) or (address[i + 1].toInt() and BYTE_MASK)
                out.append(Integer.toHexString(group))
                i += 2
            }
        }
        return out.toString()
    }

    private const val PATH_ENCODED = " \"<>^`{}|/\\?#"

    private const val QUERY_ENCODED = " \"'<>#"

    private val DOT_DOT = listOf("..", "%2e.", ".%2e", "%2e%2e")

    private const val HEX = "0123456789ABCDEF"

    private const val DELETE = 0x7f

    private const val BYTE_MASK = 0xff

    private const val NIBBLE = 4

    private const val NIBBLE_MASK = 0xf

    private const val HEX_RADIX = 16

    private const val DECIMAL = 10

    private const val MAX_GROUP_DIGITS = 4

    private const val IPV6_BYTES = 16

    private const val IPV4_BYTES = 4

    private const val IPV4_START = 12

    private const val MAPPED_PREFIX = 10

    private const val MIN_RUN_BYTES = 4

    private val FF = 0xff.toByte()
}
