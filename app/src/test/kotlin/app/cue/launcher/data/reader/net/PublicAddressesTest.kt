package app.cue.launcher.data.reader.net

import okhttp3.Dns
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertFalse
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.Test
import org.junit.jupiter.api.assertThrows
import org.junit.jupiter.params.ParameterizedTest
import org.junit.jupiter.params.provider.ValueSource
import java.net.InetAddress

class PublicAddressesTest {

    @ParameterizedTest
    @ValueSource(
        strings = [
            "0.0.0.0", "0.1.2.3", "10.0.0.1", "10.255.255.255", "100.64.0.1", "100.127.255.254", "127.0.0.1",
            "127.1.2.3", "169.254.10.10", "172.16.0.1", "172.31.255.255", "192.168.1.1", "192.0.0.8", "192.0.2.1",
            "198.18.0.1", "198.19.255.255", "198.51.100.7", "203.0.113.9", "224.0.0.1", "239.255.255.250",
            "240.0.0.1", "255.255.255.255",
            "::", "::1", "::10.0.0.1", "fc00::1", "fd12:3456::1", "fe80::1", "febf::1", "fec0::1", "ff02::1",
            "64:ff9b::c0a8:101", "64:ff9b::a00:1", "64:ff9b:1::1", "100::1", "2001:db8::1", "2002:c0a8:101::1",
        ],
    )
    fun `private, shared, local, multicast and reserved addresses are refused`(address: String) {
        assertFalse(PublicAddresses.isPublic(InetAddress.getByName(address))) { address }
    }

    @ParameterizedTest
    @ValueSource(
        strings = [
            "1.1.1.1", "8.8.8.8", "100.63.255.255", "100.128.0.1", "172.15.255.255", "172.32.0.1", "192.167.1.1",
            "198.20.0.1", "223.255.255.255", "2a00:1450:4001::200e", "2606:4700::1111", "64:ff9b::808:808",
            "2002:808:808::1",
        ],
    )
    fun `public addresses pass`(address: String) {
        assertTrue(PublicAddresses.isPublic(InetAddress.getByName(address))) { address }
    }

    @Test
    fun `an IPv4 address mapped into IPv6 is judged as IPv4, in either form Java gives it`() {
        val mapped = ByteArray(16).also {
            it[10] = 0xFF.toByte()
            it[11] = 0xFF.toByte()
            it[12] = 192.toByte()
            it[13] = 168.toByte()
            it[14] = 1
            it[15] = 1
        }

        assertFalse(PublicAddresses.isPublic(mapped))
        assertFalse(PublicAddresses.isPublic(InetAddress.getByName("::ffff:192.168.1.1")))
        assertTrue(PublicAddresses.isPublic(InetAddress.getByName("::ffff:8.8.8.8")))
    }

    @Test
    fun `a host written as an address is judged without a lookup, a number in another form is refused`() {
        assertEquals(PublicAddresses.Literal.NAME, PublicAddresses.literal("news.example"))
        assertEquals(PublicAddresses.Literal.PUBLIC, PublicAddresses.literal("93.184.216.34"))
        assertEquals(PublicAddresses.Literal.REFUSED, PublicAddresses.literal("192.168.1.1"))
        assertEquals(PublicAddresses.Literal.REFUSED, PublicAddresses.literal("127.1"))
        assertEquals(PublicAddresses.Literal.REFUSED, PublicAddresses.literal("2130706433"))
        assertEquals(PublicAddresses.Literal.REFUSED, PublicAddresses.literal("010.0.0.1"))
        assertEquals(PublicAddresses.Literal.REFUSED, PublicAddresses.literal("::1"))
        assertEquals(PublicAddresses.Literal.REFUSED, PublicAddresses.literal("fd00::1"))
        assertEquals(PublicAddresses.Literal.PUBLIC, PublicAddresses.literal("2606:4700::1111"))
    }

    @Test
    fun `a name keeps only its public addresses, and one with none fails like an unknown host`() {
        val mixed = PublicDns(fixed("10.0.0.1", "93.184.216.34", "fd00::2"))
        val private = PublicDns(fixed("192.168.0.10", "fe80::1"))

        assertEquals(listOf(InetAddress.getByName("93.184.216.34")), mixed.lookup("mixed.example"))
        assertThrows<PrivateAddressException> { private.lookup("router.example") }
    }

    private fun fixed(vararg addresses: String) = Dns { addresses.map(InetAddress::getByName) }
}
