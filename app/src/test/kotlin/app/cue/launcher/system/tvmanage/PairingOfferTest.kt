package app.cue.launcher.system.tvmanage

import org.junit.jupiter.api.Assertions.assertArrayEquals
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertFalse
import org.junit.jupiter.api.Assertions.assertNull
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.Test
import java.net.URLEncoder
import java.util.Base64

// A scanned or pasted code is untrusted input: only a whole offer of this version gets through.
class PairingOfferTest {

    private val secret = ByteArray(MANAGE_SECRET_BYTES) { (it * 13 + 7).toByte() }
    private val offer = PairingOffer("192.168.1.20", 40_123, secret, "Obývák & kino", "Hlavní profil")
    private val uri = offer.toUri()
    private val encodedSecret = Base64.getUrlEncoder().withoutPadding().encodeToString(secret)

    @Test
    fun `the code the TV shows reads back whole, surrounding whitespace aside`() {
        val back = checkNotNull(PairingOffer.parse("  $uri\n"))
        assertEquals(offer, back)
        assertArrayEquals(secret, back.secret)
        assertEquals("Obývák & kino", back.tvName)
    }

    @Test
    fun `a wrong scheme, version, port or secret is refused`() {
        listOf(
            uri.replace("cuetv:", "https:"),
            uri.replace("cuetv:pair", "cuetv:unpair"),
            uri.replace("v=1", "v=2"),
            uri.replace("v=1", "v=01x"),
            uri.replace("p=40123", "p=0"),
            uri.replace("p=40123", "p=70000"),
            uri.replace("p=40123", "p=+80"),
            uri.replace("p=40123", "p=-1"),
            uri.replace("p=40123", "p=99999999999"),
            uri.replace(encodedSecret, "AAAA"),
            uri.replace(encodedSecret, encodedSecret + "AA"),
            uri.replace(encodedSecret, encodedSecret.replaceRange(0, 1, "+")),
            uri.replace("&s=$encodedSecret", ""),
        ).forEach { hostile -> assertNull(PairingOffer.parse(hostile)) { hostile } }
    }

    @Test
    fun `a host that is no address of a home network is refused`() {
        listOf(
            "", "evil host", "a/b", "-x", "x-", "host:80", "%00", "a%2Fb", "a".repeat(300),
            // Names resolve wherever DNS says, the internet included.
            "tv.local", "evil.example.com", "localhost",
            // Addresses outside the private and link-local ranges.
            "8.8.8.8", "100.64.0.1", "127.0.0.1", "0.0.0.0", "255.255.255.255", "224.0.0.251",
            "172.15.255.255", "172.32.0.1", "192.167.1.1", "192.169.1.1", "169.253.1.1", "169.255.1.1",
            "11.0.0.1", "9.255.255.255",
            // Anything but the plain dotted quad.
            "010.0.0.1", "10.0.0", "10.0.0.1.5", "10.0.0.256", "10..0.1", "10.0.0.1 ", "0x0a.0.0.1",
            "10.0.0.-1", "10.0.0.+1", "167772161", "::1", "[fe80::1]", "fe80::1", "10.0.0.1%25eth0",
        ).forEach { host ->
            val hostile = uri.replace("h=192.168.1.20", "h=" + URLEncoder.encode(host, Charsets.UTF_8))
            assertNull(PairingOffer.parse(hostile)) { hostile }
        }
        listOf(
            "10.0.0.1", "10.255.255.255", "10.0.2.2", "172.16.0.1", "172.31.255.255", "192.168.0.1",
            "192.168.255.254", "169.254.0.1", "169.254.255.255",
        ).forEach { host ->
            assertEquals(host, PairingOffer.parse(uri.replace("h=192.168.1.20", "h=$host"))?.host)
        }
    }

    @Test
    fun `an address found on the network is tried only in the home network's ranges`() {
        assertTrue(LocalAddress.isLocal(byteArrayOf(10, 0, 2, 2)))
        assertTrue(LocalAddress.isLocal(byteArrayOf(172.toByte(), 31, 0, 1)))
        assertTrue(LocalAddress.isLocal(byteArrayOf(192.toByte(), 168.toByte(), 1, 20)))
        assertTrue(LocalAddress.isLocal(byteArrayOf(169.toByte(), 254.toByte(), 3, 4)))
        assertFalse(LocalAddress.isLocal(byteArrayOf(8, 8, 8, 8)))
        assertFalse(LocalAddress.isLocal(byteArrayOf(172.toByte(), 32, 0, 1)))
        assertFalse(LocalAddress.isLocal(byteArrayOf(100, 64, 0, 1)))
        assertFalse(LocalAddress.isLocal(byteArrayOf(127, 0, 0, 1)))
        assertFalse(LocalAddress.isLocal(ByteArray(16)))
    }

    @Test
    fun `a field given twice, a broken escape or an oversized code is refused`() {
        assertNull(PairingOffer.parse("$uri&h=10.0.0.1"))
        assertNull(PairingOffer.parse(uri.replace("tv=", "tv=%ZZ")))
        assertNull(PairingOffer.parse(uri.replace("tv=", "tv=%E")))
        assertNull(PairingOffer.parse(uri + "&x=" + "y".repeat(4096)))
        assertNull(PairingOffer.parse(""))
        assertNull(PairingOffer.parse("cuetv:pair?"))
    }

    @Test
    fun `the names lose control and direction characters and stay short`() {
        val hostile = uri.replace("tv=", "tv=%E2%80%AEevil%0A%1B").replace("pr=", "pr=" + "x".repeat(200))
        val parsed = checkNotNull(PairingOffer.parse(hostile))

        assertEquals("evilObývák & kino", parsed.tvName)
        assertEquals(PairingOffer.MAX_NAME_CHARS, parsed.profileName.length)
    }
}
