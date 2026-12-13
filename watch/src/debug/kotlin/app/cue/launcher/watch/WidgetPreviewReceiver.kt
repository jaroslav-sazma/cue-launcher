package app.cue.launcher.watch

import android.annotation.SuppressLint
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Paint
import android.util.Log
import android.view.View
import androidx.compose.remote.player.view.RemoteComposePlayer
import androidx.compose.ui.graphics.toArgb
import androidx.glance.wear.core.ContainerInfo
import androidx.glance.wear.core.RendererVersion
import androidx.glance.wear.core.WearWidgetParams
import androidx.glance.wear.core.WidgetInstanceId
import app.cue.launcher.watch.widget.CueWidget
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import androidx.core.graphics.createBitmap
import java.io.File
import kotlin.math.roundToInt

// DEBUG BUILDS ONLY, behind DUMP so only adb sends it. Renders the widget from the stored content at
// the picker's preview sizes into files/previews, to be copied into res/drawable-nodpi, or with
// --ez redraw true asks the carousel to draw it again after the stored content was written by hand:
//   adb shell am broadcast -n app.cue.launcher.debug/app.cue.launcher.watch.WidgetPreviewReceiver
// (CONTRIBUTING.md, "The watch widget"). The sizes are the glance-wear tooling's rectangular preview
// parameters, and for the tile picker the full-screen container this host binds, on a round face.
@SuppressLint("RestrictedApi")
class WidgetPreviewReceiver : BroadcastReceiver() {

    override fun onReceive(context: Context, intent: Intent) {
        val pending = goAsync()
        val app = context.applicationContext
        CoroutineScope(Dispatchers.Main).launch {
            @Suppress("TooGenericExceptionCaught")
            try {
                if (intent.getBooleanExtra(EXTRA_REDRAW, false)) {
                    CueWidget().triggerUpdateAll(app)
                    return@launch
                }
                val dir = File(app.filesDir, DIR).apply { mkdirs() }
                PREVIEWS.forEachIndexed { index, preview ->
                    render(app, preview, index, File(dir, "${preview.name}.png"))
                }
            } catch (failure: Exception) {
                Log.w(TAG, "No previews", failure)
            } finally {
                pending.finish()
            }
        }
    }

    private suspend fun render(context: Context, preview: Preview, index: Int, file: File) {
        val params = WearWidgetParams(
            WidgetInstanceId(NAMESPACE, index),
            preview.container,
            preview.width,
            preview.height,
            preview.horizontalPadding,
            preview.verticalPadding,
            preview.corner,
            RendererVersion.fromPlHostPackage(context),
        )
        val document = CueWidget().provideWidgetDataAsRawContent(context, params, false).rcDocument
        val density = context.resources.displayMetrics.density
        // The document spans the whole container and keeps the padding inside itself.
        val cardWidth = ((preview.width + 2 * preview.horizontalPadding) * density).roundToInt()
        val cardHeight = ((preview.height + 2 * preview.verticalPadding) * density).roundToInt()
        val player = RemoteComposePlayer(context).apply { setDocument(document) }
        player.measure(
            View.MeasureSpec.makeMeasureSpec(cardWidth, View.MeasureSpec.EXACTLY),
            View.MeasureSpec.makeMeasureSpec(cardHeight, View.MeasureSpec.EXACTLY),
        )
        player.layout(0, 0, cardWidth, cardHeight)
        val side = preview.round?.let { (it * density).roundToInt() }
        val image = createBitmap(side ?: cardWidth, side ?: cardHeight)
        val canvas = Canvas(image)
        val left = ((image.width - cardWidth) / 2).toFloat()
        val top = ((image.height - cardHeight) / 2).toFloat()
        val surface = Paint(Paint.ANTI_ALIAS_FLAG).apply { color = CueColorScheme.surfaceContainer.toArgb() }
        if (side == null) {
            canvas.drawColor(surface.color)
        } else {
            canvas.drawColor(Color.BLACK)
            val corner = preview.corner * density
            canvas.drawRoundRect(left, top, left + cardWidth, top + cardHeight, corner, corner, surface)
        }
        canvas.translate(left, top)
        player.draw(canvas)
        withContext(Dispatchers.IO) { file.outputStream().use { image.compress(Bitmap.CompressFormat.PNG, PNG_QUALITY, it) } }
        Log.i(TAG, "Preview ${file.name}: ${image.width}x${image.height}")
    }

    private class Preview(
        val name: String,
        val container: Int,
        val width: Float,
        val height: Float,
        val horizontalPadding: Float,
        val verticalPadding: Float,
        val corner: Float,
        val round: Float? = null,
    )

    private companion object {
        const val TAG = "CueWidgetPreview"
        const val DIR = "previews"
        const val NAMESPACE = "preview"
        const val PNG_QUALITY = 100
        const val EXTRA_REDRAW = "redraw"

        val PREVIEWS = listOf(
            Preview("cue_widget_preview_small", ContainerInfo.CONTAINER_TYPE_SMALL, 192f, 60f, 16f, 12f, 0f),
            Preview("cue_widget_preview_large", ContainerInfo.CONTAINER_TYPE_LARGE, 168f, 112f, 32f, 16f, 0f),
            Preview(
                "cue_widget_preview_tile",
                ContainerInfo.CONTAINER_TYPE_TILE_COMPAT,
                165.6f,
                114.2272f,
                8f,
                8f,
                26f,
                227f,
            ),
        )
    }
}
