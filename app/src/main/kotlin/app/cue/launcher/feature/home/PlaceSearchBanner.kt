package app.cue.launcher.feature.home

import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.foundation.LocalIndication
import androidx.compose.foundation.clickable
import androidx.compose.foundation.indication
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.safeDrawingPadding
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.platform.LocalView
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.LiveRegionMode
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.liveRegion
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import app.cue.launcher.R
import app.cue.launcher.designsystem.GlassLevel
import app.cue.launcher.designsystem.GlyphIcon
import app.cue.launcher.designsystem.LocalCueColors
import app.cue.launcher.designsystem.TileSurface
import app.cue.launcher.designsystem.Tokens
import app.cue.launcher.designsystem.effectsFastSpec
import app.cue.launcher.designsystem.toTextStyle
import app.cue.launcher.system.PlaceReader
import app.cue.launcher.system.PlaceSearch
import kotlinx.coroutines.delay

@Composable
fun PlaceSearchBanner(places: PlaceReader, onCancel: () -> Unit, modifier: Modifier = Modifier) {
    val search by places.search.collectAsStateWithLifecycle()
    // The banner fading out still shows what it said last.
    val last = remember { arrayOfNulls<PlaceSearch>(1) }
    if (search != PlaceSearch.Idle) last[0] = search
    val shown = last[0]
    val dismiss by rememberUpdatedState(places::dismiss)
    LaunchedEffect(search) {
        if (search is PlaceSearch.Saved) {
            delay(Tokens.PlaceSearch.SAVED_SHOWN_MS)
            dismiss()
        }
    }
    // The screen timing out during the search would stop the home screen, which gives the search up.
    if (search is PlaceSearch.Locating || search is PlaceSearch.Saving) KeepScreenOn()
    Box(
        modifier = modifier
            .fillMaxSize()
            .safeDrawingPadding()
            .padding(bottom = DOCK_HEIGHT + Tokens.PlaceSearch.gapAboveDock),
        contentAlignment = Alignment.BottomCenter,
    ) {
        AnimatedVisibility(
            visible = search != PlaceSearch.Idle,
            enter = fadeIn(effectsFastSpec()),
            exit = fadeOut(effectsFastSpec()),
        ) {
            shown?.let { state ->
                Banner(state = state, onSaveNow = places::saveNow, onCancel = onCancel)
            }
        }
    }
}

@Composable
private fun Banner(state: PlaceSearch, onSaveNow: () -> Unit, onCancel: () -> Unit) {
    val colors = LocalCueColors.current
    val text = when (state) {
        is PlaceSearch.Locating -> state.progress.accuracyMeters
            ?.let { stringResource(R.string.place_search_accuracy, it) }
            ?: stringResource(R.string.place_search_locating)
        is PlaceSearch.Saving -> state.accuracyMeters
            ?.let { stringResource(R.string.place_search_accuracy, it) }
            ?: stringResource(R.string.place_search_locating)
        is PlaceSearch.Saved -> stringResource(R.string.place_search_saved, state.accuracyMeters)
        PlaceSearch.Idle -> return
    }
    val spoken = spokenMilestone(state, text)
    TileSurface(
        modifier = Modifier
            .padding(horizontal = Tokens.Grid.ZoneBleed.dock)
            .fillMaxWidth(),
        level = GlassLevel.THICK,
        radius = Tokens.PlaceSearch.radius,
        contentPadding = Tokens.PlaceSearch.padding,
        shadow = Tokens.Elevation.zone,
        surface = colors.opaqueShade(GlassLevel.THICK),
    ) {
        Column(verticalArrangement = Arrangement.spacedBy(Tokens.PlaceSearch.gap)) {
            Row(
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(Tokens.PlaceSearch.gap),
            ) {
                GlyphIcon(name = PLACE_GLYPH, size = Tokens.PlaceSearch.glyph, tint = colors.textPrimary)
                Text(
                    text = text,
                    color = colors.textPrimary,
                    style = Tokens.Type.tileBody.toTextStyle(),
                    modifier = Modifier
                        .weight(1f)
                        .clearAndSetSemantics {
                            contentDescription = spoken
                            liveRegion = LiveRegionMode.Polite
                        },
                )
            }
            if (state is PlaceSearch.Locating) {
                Row(
                    modifier = Modifier.align(Alignment.End),
                    horizontalArrangement = Arrangement.spacedBy(Tokens.PlaceSearch.gap),
                ) {
                    BannerButton(label = stringResource(R.string.place_search_cancel), onClick = onCancel)
                    if (state.progress.usable) {
                        BannerButton(label = stringResource(R.string.place_search_save_now), onClick = onSaveNow)
                    }
                }
            }
        }
    }
}

// The live region speaks only at the steps that matter — searching, the first fix, a fix precise
// enough to save, saved — not at every metre the accuracy moves, which comes about once a second. A
// failure is the toast's to say.
@Composable
private fun spokenMilestone(state: PlaceSearch, text: String): String {
    val usable = stringResource(
        R.string.place_search_usable,
        (state as? PlaceSearch.Locating)?.progress?.accuracyMeters ?: 0,
    )
    val milestone = when (state) {
        is PlaceSearch.Locating -> when {
            state.progress.usable -> Milestone.USABLE
            state.progress.accuracyMeters != null -> Milestone.FIRST_FIX
            else -> Milestone.SEARCHING
        }
        is PlaceSearch.Saving -> Milestone.USABLE
        is PlaceSearch.Saved -> Milestone.SAVED
        PlaceSearch.Idle -> Milestone.SEARCHING
    }
    return remember(milestone) { if (milestone == Milestone.USABLE) usable else text }
}

private enum class Milestone { SEARCHING, FIRST_FIX, USABLE, SAVED }

@Composable
private fun BannerButton(label: String, onClick: () -> Unit) {
    val colors = LocalCueColors.current
    val interactions = remember { MutableInteractionSource() }
    Box(
        modifier = Modifier
            .heightIn(min = Tokens.PlaceSearch.touchTarget)
            .clickable(interactionSource = interactions, indication = null, role = Role.Button, onClick = onClick),
        contentAlignment = Alignment.Center,
    ) {
        TileSurface(
            modifier = Modifier
                .height(Tokens.PlaceSearch.buttonHeight)
                .clip(RoundedCornerShape(Tokens.PlaceSearch.buttonRadius))
                .indication(interactions, LocalIndication.current),
            // A step off the banner's own shade, which the opaque mode would otherwise repeat.
            level = GlassLevel.REGULAR,
            radius = Tokens.PlaceSearch.buttonRadius,
            contentPadding = Tokens.Padding.chip,
            shadow = null,
        ) {
            Text(
                text = label,
                color = colors.textPrimary,
                style = Tokens.Type.tileBody.toTextStyle(),
                maxLines = Tokens.Type.LABEL_LINES,
                overflow = Tokens.Type.labelOverflow,
                modifier = Modifier
                    .align(Alignment.Center)
                    .padding(horizontal = Tokens.PlaceSearch.buttonPadding),
            )
        }
    }
}

@Composable
private fun KeepScreenOn() {
    val view = LocalView.current
    DisposableEffect(view) {
        view.keepScreenOn = true
        onDispose { view.keepScreenOn = false }
    }
}

private const val PLACE_GLYPH = "map-marker-radius"
