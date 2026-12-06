package app.cue.launcher.feature.settings.tv

import android.util.Log
import androidx.camera.compose.CameraXViewfinder
import androidx.camera.core.CameraSelector
import androidx.camera.core.ImageAnalysis
import androidx.camera.core.ImageProxy
import androidx.camera.core.Preview
import androidx.camera.core.SurfaceRequest
import androidx.camera.lifecycle.ProcessCameraProvider
import androidx.camera.lifecycle.awaitInstance
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.lifecycle.compose.LifecycleStartEffect
import androidx.lifecycle.compose.LocalLifecycleOwner
import app.cue.launcher.R
import app.cue.launcher.designsystem.Message
import app.cue.launcher.designsystem.Tokens
import app.cue.launcher.system.tvmanage.QrDecoder
import kotlinx.coroutines.awaitCancellation
import kotlinx.coroutines.launch
import java.util.concurrent.Executors

// The camera runs from the screen's start to its stop, bound to nothing longer; each frame's
// luminance is read for a QR code on one worker thread and dropped. Only the text of a code found
// leaves it.
@Composable
internal fun QrScanner(onCode: (String) -> Unit, modifier: Modifier = Modifier) {
    val context = LocalContext.current
    val owner = LocalLifecycleOwner.current
    val scope = rememberCoroutineScope()
    val found by rememberUpdatedState(onCode)
    var request by remember { mutableStateOf<SurfaceRequest?>(null) }
    var unavailable by remember { mutableStateOf(false) }

    LifecycleStartEffect(key1 = owner) {
        val job = scope.launch {
            val provider = ProcessCameraProvider.awaitInstance(context)
            val worker = Executors.newSingleThreadExecutor { task -> Thread(task, "CueTvScanner") }
            val decoder = QrDecoder()
            val preview = Preview.Builder().build().apply { setSurfaceProvider { request = it } }
            val analysis = ImageAnalysis.Builder()
                .setBackpressureStrategy(ImageAnalysis.STRATEGY_KEEP_ONLY_LATEST)
                .build()
                .apply {
                    setAnalyzer(worker) { frame ->
                        val text = frame.use { decodeFrame(it, decoder) }
                        if (text != null) context.mainExecutor.execute { found(text) }
                    }
                }
            try {
                provider.bindToLifecycle(owner, CameraSelector.DEFAULT_BACK_CAMERA, preview, analysis)
                awaitCancellation()
            } catch (failure: IllegalArgumentException) {
                Log.i(TAG, "No camera to scan with (${failure.message})")
                unavailable = true
            } finally {
                provider.unbind(preview, analysis)
                analysis.clearAnalyzer()
                worker.shutdown()
                request = null
            }
        }
        onStopOrDispose { job.cancel() }
    }

    if (unavailable) {
        Message(text = stringResource(R.string.tv_pair_camera_unavailable))
        return
    }
    request?.let { surface ->
        CameraXViewfinder(
            surfaceRequest = surface,
            modifier = modifier
                .fillMaxWidth()
                .padding(horizontal = Tokens.Settings.surfacePadding)
                .height(Tokens.Settings.scannerHeight)
                .clip(RoundedCornerShape(Tokens.Settings.highlightRadius)),
        )
    }
}

// The luminance plane, row by row: its stride can be wider than the frame. Trap: this runs on the
// scanner's worker thread, where anything thrown would end the launcher's process; a frame that
// cannot be read is skipped.
@Suppress("TooGenericExceptionCaught")
private fun decodeFrame(frame: ImageProxy, decoder: QrDecoder): String? = try {
    frame.planes.firstOrNull()?.let { plane ->
        val buffer = plane.buffer.duplicate().apply { rewind() }
        val bytes = ByteArray(plane.rowStride * frame.height)
        buffer.get(bytes, 0, minOf(buffer.remaining(), bytes.size))
        decoder.decode(bytes, plane.rowStride, frame.width, frame.height)
    }
} catch (failure: RuntimeException) {
    Log.i(TAG, "A frame was skipped (${failure::class.java.simpleName})")
    null
}

private const val TAG = "CueTv"
