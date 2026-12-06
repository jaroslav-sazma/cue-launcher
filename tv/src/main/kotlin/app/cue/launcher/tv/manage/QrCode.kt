package app.cue.launcher.tv.manage

import android.graphics.Bitmap
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.asImageBitmap
import com.google.zxing.BarcodeFormat
import com.google.zxing.EncodeHintType
import com.google.zxing.common.BitMatrix
import com.google.zxing.qrcode.QRCodeWriter
import com.google.zxing.qrcode.decoder.ErrorCorrectionLevel

// One module per pixel and no margin: the plate around it is the quiet zone, and the image is drawn
// scaled without filtering, so the modules stay sharp.
fun qrModules(text: String): BitMatrix = QRCodeWriter().encode(
    text,
    BarcodeFormat.QR_CODE,
    0,
    0,
    mapOf(
        EncodeHintType.MARGIN to 0,
        // A screen does not smudge: the lowest correction keeps the modules few and large.
        EncodeHintType.ERROR_CORRECTION to ErrorCorrectionLevel.L,
        EncodeHintType.CHARACTER_SET to Charsets.UTF_8.name(),
    ),
)

fun qrImage(text: String, ink: Int, plate: Int): ImageBitmap {
    val modules = qrModules(text)
    val pixels = IntArray(modules.width * modules.height) { index ->
        if (modules[index % modules.width, index / modules.width]) ink else plate
    }
    return Bitmap.createBitmap(pixels, modules.width, modules.height, Bitmap.Config.ARGB_8888).asImageBitmap()
}
