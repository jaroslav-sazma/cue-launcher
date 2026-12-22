package app.cue.launcher.system

import android.graphics.Rect
import androidx.compose.ui.unit.IntRect
import kotlin.math.roundToInt
import androidx.compose.ui.geometry.Rect as ComposeRect

fun ComposeRect.toSourceBounds(): Rect = Rect(
    left.roundToInt(),
    top.roundToInt(),
    right.roundToInt(),
    bottom.roundToInt(),
)

// An anchor not placed yet reads as Zero; the launch then goes without bounds, as before it had any.
fun IntRect.toSourceBounds(): Rect? = takeIf { it != IntRect.Zero }?.run { Rect(left, top, right, bottom) }
