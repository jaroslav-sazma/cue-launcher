package app.cue.launcher.feature.reader

import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.ExperimentalMaterial3ExpressiveApi
import androidx.compose.material3.LocalTextStyle
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.TopAppBarColors
import androidx.compose.material3.TopAppBarDefaults
import androidx.compose.material3.TopAppBarState
import androidx.compose.material3.rememberTopAppBarState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Density
import androidx.compose.ui.unit.Dp

// Trap: the large bar composes the one title lambda twice, in the expanded row under displaySmall and
// in the collapsed one under titleLarge, and takes no style of its own; the provided style tells which
// row this is, so each gets its emphasized twin.
@OptIn(ExperimentalMaterial3ExpressiveApi::class)
@Composable
internal fun EmphasizedTitle(text: String) {
    val type = MaterialTheme.typography
    val expanded = LocalTextStyle.current.fontSize == type.displaySmall.fontSize
    Text(
        text = text,
        style = if (expanded) type.displaySmallEmphasized else type.titleLargeEmphasized,
        maxLines = 1,
        overflow = TextOverflow.Ellipsis,
    )
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
internal fun headerColors(): TopAppBarColors =
    TopAppBarDefaults.topAppBarColors(containerColor = readerScreen, scrolledContainerColor = readerScreen)

// A phone on its side starts with the large bar collapsed, so the list keeps the height. The limit is
// known before the bar's first layout, which would set it only after the first frame was drawn expanded.
@OptIn(ExperimentalMaterial3Api::class)
@Composable
internal fun rememberLargeBarState(): TopAppBarState {
    val compact = isCompactHeight()
    val limit = with(LocalDensity.current) {
        (largeBarExpandedHeight() - TopAppBarDefaults.LargeAppBarCollapsedHeight).toPx()
    }
    val bar = rememberTopAppBarState(
        initialHeightOffsetLimit = -limit,
        initialHeightOffset = if (compact) -limit else 0f,
    )
    LaunchedEffect(compact) { if (compact) bar.heightOffset = bar.heightOffsetLimit }
    return bar
}

// Trap: the large bar's expanded height is fixed, so a large font takes the space under its subtitle
// and sets it on the chips. It grows here by as much as its two lines of text grew with the font. A
// line keeps its ratio to the font's size, which a nonlinear font scale grows by more than it would
// grow the line's own height in sp, so lineHeight.toDp() comes out smaller than what the line really
// takes; the line is measured from the font's size.
@OptIn(ExperimentalMaterial3Api::class)
@Composable
internal fun largeBarExpandedHeight(): Dp {
    val type = MaterialTheme.typography
    val styles = listOf(type.displaySmall, type.titleMedium).filter { it.fontSize.isSp && it.lineHeight.isSp }
    val density = LocalDensity.current
    val plain = Density(density.density)
    var grown = Dp.Hairline
    styles.forEach { style ->
        val ratio = style.lineHeight.value / style.fontSize.value
        grown += with(density) { style.fontSize.toDp() } * ratio - with(plain) { style.lineHeight.toDp() }
    }
    val base = TopAppBarDefaults.LargeFlexibleAppBarWithSubtitleExpandedHeight
    return if (grown > Dp.Hairline) base + grown else base
}
