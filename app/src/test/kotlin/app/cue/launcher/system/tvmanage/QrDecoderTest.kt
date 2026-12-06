package app.cue.launcher.system.tvmanage

import com.google.zxing.BarcodeFormat
import com.google.zxing.qrcode.QRCodeWriter
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertNull
import org.junit.jupiter.api.Test

class QrDecoderTest {

    private val secret = ByteArray(MANAGE_SECRET_BYTES) { it.toByte() }
    private val offer = PairingOffer("192.168.1.20", 40_123, secret, "TV", "Main profile")

    // A camera's luminance plane, its rows wider than the frame as many sensors deliver them.
    @Test
    fun `a frame with the TV's code reads back as the offer`() {
        val side = 300
        val stride = side + 64
        val matrix = QRCodeWriter().encode(offer.toUri(), BarcodeFormat.QR_CODE, side, side)
        val plane = ByteArray(stride * side) { index ->
            val x = index % stride
            val y = index / stride
            if (x < side && matrix[x, y]) DARK else LIGHT
        }

        val text = QrDecoder().decode(plane, stride, side, side)

        assertEquals(offer, text?.let(PairingOffer::parse))
    }

    @Test
    fun `a frame without a code is nothing`() {
        assertNull(QrDecoder().decode(ByteArray(64 * 64) { LIGHT }, 64, 64, 64))
    }

    // ZXing throws IllegalArgumentException for these; on the camera's thread it would end the process.
    @Test
    fun `a frame of impossible geometry is nothing, not a crash`() {
        assertNull(QrDecoder().decode(ByteArray(16), 4, 64, 64))
        assertNull(QrDecoder().decode(ByteArray(0), 0, 0, 0))
    }

    private companion object {
        const val DARK: Byte = 0
        const val LIGHT: Byte = -1
    }
}
