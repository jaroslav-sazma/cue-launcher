package app.cue.launcher.tv.home

import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.wrapContentHeight
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.withFrameNanos
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusProperties
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.focus.onFocusChanged
import androidx.compose.ui.graphics.CompositingStrategy
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.IntOffset
import androidx.tv.material3.ClickableSurfaceDefaults
import androidx.tv.material3.LocalContentColor
import androidx.tv.material3.Surface
import androidx.tv.material3.Text
import app.cue.launcher.designsystem.GlyphIcon
import app.cue.launcher.designsystem.toTextStyle
import app.cue.launcher.tv.R
import app.cue.launcher.tv.LocalTvAppearance
import app.cue.launcher.tv.TvTokens
import app.cue.launcher.tv.currentReducedMotion
import app.cue.launcher.tv.moveSpec
import app.cue.launcher.tv.news.NewsItem
import app.cue.launcher.tv.spec

// Discover (01-UX-CHOVANI.md §6): a row of everything new, then one per genre, always in the news
// detail's layout — the focused row stands where Home's News row stands under its detail, the rows
// above it have slid up behind the detail. Without a usable key the hero explains what is missing and
// the one control here leads to the key (§2, §13).
@Composable
internal fun DiscoverPage(
    state: TvHomeState,
    onOpen: (NewsItem) -> Unit,
    modifier: Modifier = Modifier,
    detail: @Composable () -> Unit,
) {
    // Outside the rows: the last of them leaving takes no effect with it that the focus still needs.
    DiscoverPendingFocusEffect(state)
    Box(modifier.fillMaxSize()) {
        val discover = state.discover
        when {
            discover.rows.isNotEmpty() -> {
                detail()
                DiscoverRows(state, onOpen)
            }
            state.hasNewsKey == false -> KeyButton(
                ghost = state.ghost?.area == AnchorArea.Discover,
                headerEntry = state.header.entryFor(TvPage.Discover),
                onClick = { state.openSettings(PanelReturn.Discover, SettingsPage.NewsKey) },
                modifier = Modifier
                    .padding(start = TvTokens.Layout.Safe.horizontal, top = TvTokens.Discover.top)
                    .focusRequester(state.discoverEntry),
            )
        }
    }
}

@Composable
private fun DiscoverRows(state: TvHomeState, onOpen: (NewsItem) -> Unit) {
    val discover = state.discover
    val rows = discover.rows
    val step = TvTokens.NewsRow.height + TvTokens.Discover.rowGap
    val reduced = currentReducedMotion
    val spec = TvTokens.Motion.heroToNewsDetail.moveSpec<Float>(reduced)
    val active by animateFloatAsState(discover.activeIndex.toFloat(), spec, label = "discoverRow")
    val ghost = state.ghost?.takeIf { it.area == AnchorArea.Discover }
    val allTitle = stringResource(R.string.tv_discover_row_all)
    // Unbounded: the rows run on below the screen's edge, each at its full height.
    Column(
        modifier = Modifier
            .wrapContentHeight(align = Alignment.Top, unbounded = true)
            .offset { IntOffset(0, (TvTokens.Layout.HeroNews.rowTop - step * active).roundToPx()) }
            .onFocusChanged { discover.hasFocus = it.hasFocus },
        verticalArrangement = Arrangement.spacedBy(TvTokens.Discover.rowGap),
    ) {
        rows.forEachIndexed { index, row ->
            key(row.id) {
                val rowState = discover.rowState(row.id)
                // A row above the focused one has gone up behind the detail.
                val shown by animateFloatAsState(
                    targetValue = if (index < discover.activeIndex) 0f else 1f,
                    animationSpec = TvTokens.Motion.focusScale.spring.spec(reduced),
                    label = "discoverRowAlpha",
                )
                val dim = rememberRowAlpha(discoverRowDimmed(row.id, index, discover.activeIndex, ghost))
                // The rows around lead to their remembered cards, asked for when focus moves; read
                // here, a step in one row would recompose every row (see rowEdges).
                val above = rows.getOrNull(index - 1)?.id
                val below = rows.getOrNull(index + 1)?.id
                val up = { above?.let(discover::entryRequester) ?: state.header.entryFor(TvPage.Discover) }
                val down = { below?.let(discover::entryRequester) ?: FocusRequester.Cancel }
                RowPendingFocusEffect(rowState, away = up)
                PosterRow(
                    title = row.genre?.name ?: allTitle,
                    state = rowState,
                    up = up,
                    down = down,
                    onOpen = onOpen,
                    onOptions = { item -> state.showNewsOptions(item, row.id) },
                    ghostKey = if (ghost?.key == row.id) rowState.rememberedKey else null,
                    modifier = Modifier
                        .graphicsLayer {
                            alpha = shown * dim.value
                            compositingStrategy = CompositingStrategy.ModulateAlpha
                        }
                        .onFocusChanged { if (it.hasFocus) discover.onRowFocused(row.id) },
                )
            }
        }
    }
}

// The focused row that vanished hands focus to the row now at its place, or out to the header.
@Composable
private fun DiscoverPendingFocusEffect(state: TvHomeState) {
    val discover = state.discover
    val pending = discover.pendingFocus
    LaunchedEffect(pending) {
        if (pending == null) return@LaunchedEffect
        val target = when (pending) {
            is PendingFocus.Card -> discover.entryRequester(pending.key)
            PendingFocus.Away -> state.header.entryFor(TvPage.Discover)
        }
        repeat(FOCUS_ATTEMPT_FRAMES) {
            withFrameNanos {}
            if (target?.requestFocus() == true) {
                discover.onPendingFocusHandled()
                return@LaunchedEffect
            }
        }
        discover.onPendingFocusHandled()
    }
}

@Composable
private fun KeyButton(ghost: Boolean, headerEntry: FocusRequester, onClick: () -> Unit, modifier: Modifier = Modifier) {
    val pageActive = LocalPageActive.current
    Surface(
        onClick = onClick,
        modifier = modifier
            .anchorGhost(rememberGhostAlpha(ghost), TvTokens.Apps.searchShape)
            .focusProperties {
                canFocus = pageActive()
                up = headerEntry
                down = FocusRequester.Cancel
                left = FocusRequester.Cancel
                right = FocusRequester.Cancel
            }
            .height(TvTokens.Discover.height),
        shape = ClickableSurfaceDefaults.shape(TvTokens.Apps.searchShape),
        colors = ClickableSurfaceDefaults.colors(
            containerColor = LocalTvAppearance.current.glass.regularOnFlatBg,
            contentColor = TvTokens.Colors.textPrimary,
            focusedContainerColor = TvTokens.Focus.Control.fill,
            focusedContentColor = TvTokens.Focus.Control.content,
            pressedContainerColor = TvTokens.Focus.Control.fill,
            pressedContentColor = TvTokens.Focus.Control.content,
        ),
        scale = ClickableSurfaceDefaults.scale(
            focusedScale = TvTokens.Focus.Control.SCALE,
            pressedScale = TvTokens.Focus.Control.SCALE,
        ),
    ) {
        Row(
            modifier = Modifier
                .align(Alignment.CenterStart)
                .padding(horizontal = TvTokens.Discover.paddingH),
            horizontalArrangement = Arrangement.spacedBy(TvTokens.Discover.gap),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            GlyphIcon(name = GLYPH_KEY, size = TvTokens.Discover.glyph, tint = LocalContentColor.current)
            Text(
                text = stringResource(R.string.tv_discover_enter_key),
                style = TvTokens.Apps.searchText.spec.toTextStyle(LocalContentColor.current),
                maxLines = 1,
            )
        }
    }
}

private const val GLYPH_KEY = "key-variant"
