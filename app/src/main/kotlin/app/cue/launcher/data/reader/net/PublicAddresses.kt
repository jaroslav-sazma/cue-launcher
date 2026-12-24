package app.cue.launcher.data.reader.net

import okhttp3.Dns
import java.net.InetAddress
import java.net.UnknownHostException

// Whether the reader's fetcher may connect to an address: never a private, shared, link-local,
// loopback, multicast or reserved one. ACCESS_LOCAL_NETWORK, once granted for Home Assistant, covers
// the reader's process too, and a feed, a page or a redirect must not reach into the network the
// phone is on. InetAddress.isSiteLocalAddress is not enough: it knows neither IPv6's unique local
// addresses, nor carrier-grade NAT, nor the IPv4 inside a NAT64 address.
object PublicAddresses {

    fun isPublic(address: InetAddress): Boolean = isPublic(address.address)

    fun isPublic(bytes: ByteArray): Boolean = when (bytes.size) {
        IPV4_BYTES -> ipv4IsPublic(bytes.map { it.toInt() and BYTE })
        IPV6_BYTES -> ipv6IsPublic(bytes.map { it.toInt() and BYTE })
        else -> false
    }

    // OkHttp connects to a host written as an address without asking Dns, so such a host is judged
    // here. It counts as an address where OkHttp's own test (digits and dots, or a colon) says so; of
    // those only a plain dotted quad and IPv6 are read, and anything else ("127.1", "2130706433"),
    // which the resolver would still take for an address, is refused.
    fun literal(host: String): Literal {
        val bytes = when {
            ':' in host -> ipv6Bytes(host)
            DIGITS_AND_DOTS.matches(host) -> DOTTED_QUAD.matchEntire(host)
                ?.groupValues?.drop(1)?.map(String::toInt)?.map(Int::toByte)?.toByteArray()
            else -> return Literal.NAME
        }
        return if (bytes != null && isPublic(bytes)) Literal.PUBLIC else Literal.REFUSED
    }

    enum class Literal { NAME, PUBLIC, REFUSED }

    private fun ipv6Bytes(host: String): ByteArray? = if (IPV6_CHARACTERS.matches(host)) {
        try {
            // Only ever a literal here, which InetAddress parses without a lookup.
            InetAddress.getByName(host.removeSurrounding("[", "]")).address
        } catch (_: UnknownHostException) {
            null
        }
    } else {
        null
    }

    @Suppress("CyclomaticComplexMethod", "MagicNumber")
    private fun ipv4IsPublic(octets: List<Int>): Boolean {
        val (a, b, c) = octets
        return when {
            a == 0 || a == 10 || a == 127 || a >= 224 -> false
            a == 100 && b in 64..127 -> false
            a == 169 && b == 254 -> false
            a == 172 && b in 16..31 -> false
            a == 192 && b == 168 -> false
            a == 192 && b == 0 && (c == 0 || c == 2) -> false
            a == 198 && (b == 18 || b == 19) -> false
            a == 198 && b == 51 && c == 100 -> false
            a == 203 && b == 0 && c == 113 -> false
            else -> true
        }
    }

    @Suppress("CyclomaticComplexMethod", "MagicNumber")
    private fun ipv6IsPublic(bytes: List<Int>): Boolean {
        val first = (bytes[0] shl 8) or bytes[1]
        val second = (bytes[2] shl 8) or bytes[3]
        val zeroHead = bytes.take(10).all { it == 0 }
        return when {
            // ::/96, the unspecified address, loopback and the old IPv4-compatible form.
            zeroHead && bytes[10] == 0 && bytes[11] == 0 -> false
            // ::ffff:0:0/96, an IPv4 address mapped; Java turns most into Inet4Address already.
            zeroHead && bytes[10] == 0xFF && bytes[11] == 0xFF -> ipv4IsPublic(bytes.takeLast(4))
            // 64:ff9b::/96, NAT64: the IPv4 address it carries decides.
            first == 0x64 && second == 0xFF9B && bytes.subList(4, 12).all { it == 0 } -> ipv4IsPublic(bytes.takeLast(4))
            // 64:ff9b:1::/48, NAT64 for local use.
            first == 0x64 && second == 0xFF9B -> false
            // 100::/64, discard only.
            first == 0x100 && bytes.subList(2, 8).all { it == 0 } -> false
            // 2001:db8::/32, documentation.
            first == 0x2001 && second == 0x0DB8 -> false
            // 2002::/16, 6to4: the IPv4 address in the next 32 bits decides.
            first == 0x2002 -> ipv4IsPublic(bytes.subList(2, 6))
            // fc00::/7 unique local, fe80::/10 link-local, fec0::/10 the old site-local, ff00::/8 multicast.
            (bytes[0] and 0xFE) == 0xFC -> false
            bytes[0] == 0xFE && (bytes[1] and 0xC0) in setOf(0x80, 0xC0) -> false
            bytes[0] == 0xFF -> false
            else -> true
        }
    }

    private const val IPV4_BYTES = 4

    private const val IPV6_BYTES = 16

    private const val BYTE = 0xFF

    private val DIGITS_AND_DOTS = Regex("""[\d.]+""")

    private const val OCTET = """(25[0-5]|2[0-4]\d|1\d\d|[1-9]?\d)"""

    private val DOTTED_QUAD = Regex("""$OCTET\.$OCTET\.$OCTET\.$OCTET""")

    private val IPV6_CHARACTERS = Regex("""\[?[0-9A-Fa-f:.]+]?""")
}

class PrivateAddressException(host: String) : UnknownHostException("$host has no public address")

// Names are judged after they are resolved, and OkHttp connects only to what this returns, so a name
// that resolves to a private address is never reached, whatever it changes to later.
class PublicDns(private val upstream: Dns = Dns.SYSTEM) : Dns {

    override fun lookup(hostname: String): List<InetAddress> =
        upstream.lookup(hostname).filter(PublicAddresses::isPublic).ifEmpty { throw PrivateAddressException(hostname) }
}
