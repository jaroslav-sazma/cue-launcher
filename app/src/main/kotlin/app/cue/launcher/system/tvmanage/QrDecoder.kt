package app.cue.launcher.system.tvmanage

import com.google.zxing.BarcodeFormat
import com.google.zxing.BinaryBitmap
import com.google.zxing.DecodeHintType
import com.google.zxing.PlanarYUVLuminanceSource
import com.google.zxing.ReaderException
import com.google.zxing.common.HybridBinarizer
import com.google.zxing.qrcode.QRCodeReader

// A camera frame's luminance plane to the text of the QR code in it, or null for a frame that holds
// none — most of them, while the code is being brought into view.
class QrDecoder {

    private val reader = QRCodeReader()
    private val hints = mapOf(
        DecodeHintType.POSSIBLE_FORMATS to listOf(BarcodeFormat.QR_CODE),
        DecodeHintType.TRY_HARDER to true,
    )

    // Trap: a frame of odd geometry or a corrupt code can throw more than ReaderException from deep in
    // ZXing, on the camera's worker thread, where it would end the launcher's process.
    @Suppress("TooGenericExceptionCaught")
    fun decode(luminance: ByteArray, rowStride: Int, width: Int, height: Int): String? = try {
        val source = PlanarYUVLuminanceSource(luminance, rowStride, height, 0, 0, width, height, false)
        reader.decode(BinaryBitmap(HybridBinarizer(source)), hints).text
    } catch (_: ReaderException) {
        null
    } catch (_: RuntimeException) {
        null
    } finally {
        reader.reset()
    }
}
