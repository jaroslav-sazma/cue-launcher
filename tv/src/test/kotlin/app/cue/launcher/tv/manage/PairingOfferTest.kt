package app.cue.launcher.tv.manage

import app.cue.launcher.system.tvmanage.MANAGE_SECRET_BYTES
import app.cue.launcher.system.tvmanage.PairingOffer
import com.google.zxing.BinaryBitmap
import com.google.zxing.RGBLuminanceSource
import com.google.zxing.common.HybridBinarizer
import com.google.zxing.qrcode.QRCodeReader
import org.junit.jupiter.api.Assertions.assertArrayEquals
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertFalse
import org.junit.jupiter.api.Assertions.assertNull
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.Test

class PairingOfferTest {

    private val secret = ByteArray(MANAGE_SECRET_BYTES) { (it * 13 + 255).toByte() }
    private val offer = PairingOffer("192.168.1.20", 40_123, secret, "Obývák & kino", "Main profile")

    @Test
    fun `the URI carries every field and reads back`() {
        val uri = offer.toUri()

        assertTrue(uri.startsWith("cuetv:pair?v=1&h=192.168.1.20&p=40123&s="))
        assertFalse(uri.substringAfter("&s=").substringBefore('&').any { it in "+/=" })
        assertTrue(uri.contains("&tv=Ob%C3%BDv%C3%A1k%20%26%20kino&pr=Main%20profile"))
        val back = PairingOffer.parse(uri)!!
        assertEquals(offer, back)
        assertArrayEquals(secret, back.secret)
    }

    @Test
    fun `anything but a whole offer is refused`() {
        val uri = offer.toUri()
        assertNull(PairingOffer.parse(uri.replace("cuetv:", "https:")))
        assertNull(PairingOffer.parse(uri.replace("&p=40123", "&p=70000")))
        assertNull(PairingOffer.parse(uri.replace("&h=192.168.1.20", "")))
        assertNull(PairingOffer.parse(uri.substringBefore("&s=") + "&s=AAAA"))
    }

    @Test
    fun `the code on screen reads back as the URI`() {
        val uri = offer.toUri()
        val modules = qrModules(uri)
        val quiet = 4
        val scale = 4
        val side = (modules.width + 2 * quiet) * scale
        val pixels = IntArray(side * side) { index ->
            val x = index % side / scale - quiet
            val y = index / side / scale - quiet
            val dark = x in 0 until modules.width && y in 0 until modules.height && modules[x, y]
            if (dark) BLACK else WHITE
        }
        val bitmap = BinaryBitmap(HybridBinarizer(RGBLuminanceSource(side, side, pixels)))

        assertEquals(uri, QRCodeReader().decode(bitmap).text)
    }

    private companion object {
        const val BLACK = 0xFF000000.toInt()
        const val WHITE = 0xFFFFFFFF.toInt()
    }
}
