package app.cue.launcher.designsystem

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.tooling.preview.Preview
import androidx.compose.ui.unit.dp
import com.android.tools.screenshot.PreviewTest

class PageIndicatorPreviews {

    @PreviewTest
    @Preview(name = "page-indicator-swipe", widthDp = 120, heightDp = 200)
    @Composable
    fun pageIndicatorThroughASwipe() {
        CueTheme(wallpaperLuminance = 0.08, isDark = true) {
            Column(
                modifier = Modifier
                    .size(width = 120.dp, height = 200.dp)
                    .background(Color(0xFF13181C))
                    .padding(Tokens.Grid.gutter),
                verticalArrangement = Arrangement.SpaceEvenly,
                horizontalAlignment = Alignment.CenterHorizontally,
            ) {
                listOf(1f, 0.9f, 0.75f, 0.4f, 0f).forEach { position ->
                    PageIndicator(
                        pageCount = 2,
                        position = { position },
                        pageLabel = { "" },
                        onSelectPage = {},
                        actionCue = PageActionCue(label = "", onRun = {}).takeIf { position == 1f },
                    )
                }
            }
        }
    }
}
