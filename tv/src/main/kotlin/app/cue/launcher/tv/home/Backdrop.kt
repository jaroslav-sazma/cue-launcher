package app.cue.launcher.tv.home

import androidx.compose.animation.Crossfade
import androidx.compose.animation.core.tween
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalDensity
import app.cue.launcher.tv.TvTokens
import coil3.compose.AsyncImage
import coil3.request.ImageRequest

// The scrims span the whole canvas as in the design, not just the image, so their stops are
// fractions of the canvas; below the image the bottom one has already reached the flat ground.
@Composable
internal fun Backdrop(image: BackdropImage?, modifier: Modifier = Modifier) {
    Crossfade(
        targetState = image,
        modifier = modifier.fillMaxSize(),
        animationSpec = tween(TvTokens.Backdrop.FADE_MS),
        label = "backdrop",
    ) { shown ->
        if (shown != null) BackdropImage(shown)
    }
}

@Composable
private fun BackdropImage(image: BackdropImage) {
    val context = LocalContext.current
    val density = LocalDensity.current
    val request = remember(image, density) {
        with(density) {
            ImageRequest.Builder(context)
                .data(image.uri)
                .size(TvTokens.Canvas.width.roundToPx(), image.height.roundToPx())
                .build()
        }
    }
    Box(Modifier.fillMaxSize()) {
        AsyncImage(
            model = request,
            contentDescription = null,
            modifier = Modifier
                .fillMaxWidth()
                .height(image.height),
            contentScale = ContentScale.Crop,
        )
        Box(
            Modifier
                .fillMaxSize()
                .background(TvTokens.Backdrop.dimAll)
                .background(scrimLeft)
                .background(scrimBottom),
        )
    }
}

@Suppress("SpreadOperator")
private val scrimLeft = Brush.horizontalGradient(*scrimStops(TvTokens.Backdrop.scrimLeft))

@Suppress("SpreadOperator")
private val scrimBottom = Brush.verticalGradient(*scrimStops(TvTokens.Backdrop.scrimBottom))

private fun scrimStops(stops: List<TvTokens.ScrimStop>) =
    stops.map { it.position to TvTokens.Colors.bg.copy(alpha = it.alpha) }.toTypedArray()
