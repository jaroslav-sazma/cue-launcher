package app.cue.launcher.designsystem

import androidx.compose.runtime.Composable
import androidx.compose.runtime.Stable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.layout.LayoutCoordinates
import androidx.compose.ui.layout.boundsInWindow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.IntRect
import kotlin.math.roundToInt

@Stable
class MenuAnchor private constructor(
    private val source: () -> IntRect,
    val press: IntOffset?,
    val width: Dp,
    val decoration: MenuDecoration?,
) {
    constructor(
        bounds: IntRect,
        press: IntOffset? = null,
        width: Dp = Tokens.Menu.width,
        decoration: MenuDecoration? = null,
    ) : this({ bounds }, press, width, decoration)

    constructor(
        bounds: MenuAnchorBounds,
        press: IntOffset? = null,
        width: Dp = Tokens.Menu.width,
        decoration: MenuDecoration? = null,
    ) : this(bounds::current, press, width, decoration)

    // Read in the menu's layout and never in composition, see MenuAnchorBounds; the backdrop keeps
    // a frozen copy, as it lifts the cell from where the menu opened.
    val bounds: IntRect get() = source()

    val pressPoint: IntOffset get() = press ?: bounds.center

    internal fun frozen(): MenuAnchor = MenuAnchor(bounds, press, width, decoration)
}

// A cell's bounds change on every frame of a swipe, a scroll or a folder's animation. Read only by
// an open menu's layout, they move the menu with its cell; read in the cell's composition, they
// recomposed every cell on every such frame.
@Stable
class MenuAnchorBounds internal constructor() {
    private var bounds by mutableStateOf(IntRect.Zero)

    fun current(): IntRect = bounds

    fun follow(coordinates: LayoutCoordinates) {
        val window = coordinates.boundsInWindow()
        bounds = IntRect(
            left = window.left.roundToInt(),
            top = window.top.roundToInt(),
            right = window.right.roundToInt(),
            bottom = window.bottom.roundToInt(),
        )
    }
}

@Composable
fun rememberMenuAnchorBounds(vararg keys: Any?): MenuAnchorBounds = remember(*keys) { MenuAnchorBounds() }
