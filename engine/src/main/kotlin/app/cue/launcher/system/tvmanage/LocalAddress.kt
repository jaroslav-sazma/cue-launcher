package app.cue.launcher.system.tvmanage

// Where a TV may be: an IPv4 address of a home network — private (10/8, 172.16/12, 192.168/16) or
// link-local (169.254/16). A code and a service found on the network are untrusted, and the phone
// sends a TV the News key, so neither may point it at a host on the internet. 10.0.2.2, the
// emulator's way to its host, is private too.
object LocalAddress {

    private const val OCTETS = 4
    private const val MAX_OCTET = 255
    private const val MAX_OCTET_DIGITS = 3

    // Only the plain dotted quad: no leading zeros, which some parsers read as octal, and no short
    // or hexadecimal forms.
    fun parse(text: String): ByteArray? {
        val octets = text.split('.').mapNotNull { part ->
            val canonical = part.length in 1..MAX_OCTET_DIGITS && part.all { it in '0'..'9' } &&
                (part.length == 1 || part[0] != '0')
            part.takeIf { canonical }?.toInt()?.takeIf { it <= MAX_OCTET }
        }
        val whole = octets.size == OCTETS && text.count { it == '.' } == OCTETS - 1
        return if (whole) ByteArray(OCTETS) { octets[it].toByte() } else null
    }

    @Suppress("MagicNumber") // the ranges' own numbers
    fun isLocal(address: ByteArray): Boolean {
        if (address.size != OCTETS) return false
        val first = address[0].toInt() and MAX_OCTET
        val second = address[1].toInt() and MAX_OCTET
        return first == 10 ||
            (first == 172 && second in 16..31) ||
            (first == 192 && second == 168) ||
            (first == 169 && second == 254)
    }

    fun isLocal(text: String): Boolean = parse(text)?.let(::isLocal) ?: false
}
