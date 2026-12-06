package app.cue.launcher.tv.home

import androidx.compose.ui.unit.Dp
import app.cue.launcher.tv.TvTokens

// What stands behind the title in focus (02-DESIGN-TOKENY.md §4): Home's compact hero has a band at
// the top, the news detail the whole upper part down to its row, under the header.
internal sealed interface BackdropImage {
    val uri: String
    val height: Dp

    data class Continue(override val uri: String) : BackdropImage {
        override val height: Dp get() = TvTokens.Backdrop.homeHeight
    }

    data class News(override val uri: String) : BackdropImage {
        override val height: Dp get() = TvTokens.Canvas.height
    }
}
